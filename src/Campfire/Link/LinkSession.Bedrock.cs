using System;
using System.Net;
using System.Threading;
using System.Threading.Tasks;
using Campfire.Link.Bedrock;
using Campfire.Link.Room;
using Campfire.Link.Runtime;

namespace Campfire.Link
{
    /// <summary>Rooms for Bedrock Edition worlds.</summary>
    internal sealed partial class LinkSession
    {
        /// <summary>Longest name of the room in the game's LAN list.</summary>
        private const int MaxBedrockEntry = 48;

        private static readonly TimeSpan BedrockRetryDelay = TimeSpan.FromSeconds(2);

        private BedrockHost _bedrockHost;
        private BedrockGuest _bedrockGuest;

        /// <summary>Guest: the host's UDP tunnel port that is forwarded to this computer.</summary>
        private int _bedrockTunnelPort;

        /// <summary>The world of a Bedrock room, or <c>null</c> before it is known and in Java rooms.</summary>
        public BedrockWorld BedrockWorld => _bedrockHost?.World ?? _bedrockGuest?.World;

        // ======================== Host ========================

        /// <summary>Host: waits for a Bedrock world on this computer, opens the room for it and keeps it running.</summary>
        private async Task HostBedrockAsync(CancellationTokenSource run, RoomCode reuseCode)
        {
            var token = run.Token;
            SetStep(LinkStep.World, StepState.Active);
            var bedrock = BedrockHost.Start();
            _bedrockHost = bedrock;
            bedrock.WorldChanged += () => Post(run, () => { });
            var world = bedrock.WaitForWorldAsync(token);
            await InstallComponentAsync(token);
            await world;
            token.ThrowIfCancellationRequested();
            SetStep(LinkStep.World, StepState.Done);

            SetStep(LinkStep.Network, StepState.Active);
            Code = reuseCode ?? RoomCode.Create();
            _self = PlayerProfile.CreateLocal(PlayerKind.Host, withAccount: false);
            _server = RoomServer.Start(_self, bedrock);
            _server.Room = CurrentRoomInfo();
            _server.PlayersChanged += (sender, e) => Post(run, () => Players = _server?.GetPlayers() ?? Players);

            // The room reaches the room service and the tunnel port, and nothing else on this computer.
            var config = CreateConfig(Code, RoomProtocol.HostNamePrefix + _server.Port, RoomProtocol.HostAddress);
            config.TcpWhitelist.Add(_server.Port.ToString());
            config.UdpWhitelist.Add(bedrock.TunnelPort.ToString());
            await OpenRoomAsync(config, run);
            await MonitorHostAsync(run);
        }

        // ======================== Guest ========================

        /// <summary>Guest: enters a Bedrock room over the connected room service and keeps it running.</summary>
        private async Task JoinBedrockAsync(CancellationTokenSource run)
        {
            var token = run.Token;
            _self = WithHostConnection(PlayerProfile.CreateLocal(PlayerKind.Local, withAccount: false));
            await _client.SendHeartbeatAsync(_self, token);
            Players = MarkLocal(await _client.GetPlayersAsync(token));

            var guest = BedrockGuest.Start(() => BedrockEntryName);
            _bedrockGuest = guest;
            guest.WorldChanged += () => Post(run, () => { });
            _bedrockTunnelPort = 0;
            BedrockLink link = null;
            for (int i = 0; i < 3 && link == null; i++)
                link = await OpenBedrockLinkAsync(guest, token);
            if (link == null)
                throw new LinkException("Link.Error.HostNoAnswer");
            _ = KeepBedrockLinkAsync(guest, link, token);

            ShowJoined();
            _ = FetchRoomInfoAsync(run);
            _ = KeepAliveAsync(run);
            await MonitorGuestAsync(run);
        }

        /// <summary>Guest: serves the signaling connection and opens a new one whenever it ends.</summary>
        private async Task KeepBedrockLinkAsync(BedrockGuest guest, BedrockLink link, CancellationToken token)
        {
            try
            {
                while (true)
                {
                    if (link != null)
                    {
                        await guest.ServeAsync(link, token);
                        token.ThrowIfCancellationRequested();
                        LinkLog.Warn("The Bedrock signaling connection ended; connecting again.");
                    }
                    await Task.Delay(BedrockRetryDelay, token);
                    link = await OpenBedrockLinkAsync(guest, token);
                }
            }
            catch (OperationCanceledException)
            {
            }
        }

        /// <summary>
        /// Guest: a new signaling connection to the host, with its tunnel port forwarded to this computer. Returns
        /// <c>null</c> when the host does not answer or refuses, or the port cannot be forwarded.
        /// </summary>
        private async Task<BedrockLink> OpenBedrockLinkAsync(BedrockGuest guest, CancellationToken token)
        {
            var client = await ConnectServiceAsync(token);
            if (client == null)
                return null;
            try
            {
                var opened = await client.OpenBedrockAsync(_self.MachineId, token);
                if (opened == null)
                {
                    client.Dispose();
                    return null;
                }
                var (link, tunnelPort) = opened.Value;
                if (tunnelPort != _bedrockTunnelPort)
                {
                    var local = new IPEndPoint(IPAddress.Loopback, EasyTierInstance.FindFreePort());
                    if (!await _network.AddPortForwardAsync("udp", local, new IPEndPoint(_hostAddress, tunnelPort), token))
                    {
                        LinkLog.Warn("The host's Bedrock tunnel port could not be forwarded.");
                        link.Dispose();
                        return null;
                    }
                    _bedrockTunnelPort = tunnelPort;
                    guest.Tunnel = local;
                    LinkLog.Info($"The host's Bedrock world is reachable through local UDP port {local.Port}.");
                }
                return link;
            }
            catch (Exception ex) when (RoomClient.IsConnectionError(ex) && !token.IsCancellationRequested)
            {
                client.Dispose();
                return null;
            }
            catch
            {
                client.Dispose();
                throw;
            }
        }

        /// <summary>Guest: the name of a Bedrock room in the game's LAN list; also read from a worker thread.</summary>
        public string BedrockEntryName
        {
            get
            {
                string name = BedrockWorld.Plain(LanEntryText());
                return name.Length <= MaxBedrockEntry ? name : name.Substring(0, MaxBedrockEntry);
            }
        }
    }
}
