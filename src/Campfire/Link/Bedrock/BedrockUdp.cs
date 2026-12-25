using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Threading;

namespace Campfire.Link.Bedrock
{
    /// <summary>UDP helpers and the addresses of this computer.</summary>
    internal static class BedrockUdp
    {
        /// <summary>Control code that turns off the error a UDP socket reports after a datagram was refused.</summary>
        private const int IgnoreRefusedDatagrams = -1744830452;

        private const int BufferSize = 1 << 20;

        private static readonly TimeSpan AddressLifetime = TimeSpan.FromSeconds(5);

        private static readonly object AddressLock = new object();
        private static HashSet<IPAddress> _addresses = new HashSet<IPAddress>();
        private static DateTime _addressesRead;

        /// <summary>Opens a port on an address: the preferred one when it is free, or any free one.</summary>
        public static Socket Open(IPAddress address, int preferredPort)
        {
            try
            {
                return Bind(address, preferredPort);
            }
            catch (SocketException)
            {
                return Bind(address, 0);
            }
        }

        public static Socket Open(IPAddress address)
        {
            return Bind(address, 0);
        }

        /// <summary>Opens one port; throws a <see cref="SocketException"/> when it is taken.</summary>
        public static Socket OpenExactly(IPAddress address, int port)
        {
            return Bind(address, port);
        }

        private static Socket Bind(IPAddress address, int port)
        {
            var socket = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
            try
            {
                socket.ReceiveBufferSize = BufferSize;
                socket.SendBufferSize = BufferSize;
                socket.IOControl(IgnoreRefusedDatagrams, new byte[4], null);
                socket.Bind(new IPEndPoint(address, port));
                return socket;
            }
            catch
            {
                socket.Close();
                throw;
            }
        }

        public static int PortOf(Socket socket)
        {
            return ((IPEndPoint)socket.LocalEndPoint).Port;
        }

        /// <summary>Receives on a background thread until <paramref name="closed"/> returns true.</summary>
        public static void ReceiveLoop(Socket socket, string name, Func<bool> closed, Action<byte[], int, IPEndPoint> handle)
        {
            var thread = new Thread(() =>
            {
                var buffer = new byte[65535];
                while (!closed())
                {
                    int length;
                    EndPoint from = new IPEndPoint(IPAddress.Any, 0);
                    try
                    {
                        length = socket.ReceiveFrom(buffer, ref from);
                    }
                    catch (ObjectDisposedException)
                    {
                        return;
                    }
                    catch (SocketException)
                    {
                        if (closed())
                            return;
                        Thread.Sleep(10);
                        continue;
                    }
                    try
                    {
                        handle(buffer, length, (IPEndPoint)from);
                    }
                    catch (Exception ex)
                    {
                        LinkLog.Warn(name + ": a datagram could not be handled: " + ex.Message);
                    }
                }
            });
            thread.IsBackground = true;
            thread.Name = name;
            thread.Start();
        }

        public static void Send(Socket socket, byte[] data, IPEndPoint target)
        {
            Send(socket, data, data.Length, target);
        }

        public static void Send(Socket socket, byte[] data, int length, IPEndPoint target)
        {
            try
            {
                socket.SendTo(data, 0, length, SocketFlags.None, target);
            }
            catch (Exception ex) when (ex is SocketException || ex is ObjectDisposedException)
            {
            }
        }

        /// <summary>IPv4 addresses of the active adapters, those with a gateway first.</summary>
        public static List<IPAddress> AdapterAddresses()
        {
            try
            {
                return NetworkInterface.GetAllNetworkInterfaces()
                    .Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
                    .Select(n => n.GetIPProperties())
                    .OrderByDescending(p => p.GatewayAddresses.Any(g => g.Address.AddressFamily == AddressFamily.InterNetwork))
                    .SelectMany(p => p.UnicastAddresses.Select(a => a.Address))
                    .Where(a => a.AddressFamily == AddressFamily.InterNetwork && !a.ToString().StartsWith("169.254.", StringComparison.Ordinal))
                    .Distinct()
                    .ToList();
            }
            catch (NetworkInformationException)
            {
                return new List<IPAddress>();
            }
        }

        /// <summary>Whether the address belongs to this computer.</summary>
        public static bool IsThisComputer(IPAddress address)
        {
            if (IPAddress.IsLoopback(address))
                return true;
            lock (AddressLock)
            {
                if (DateTime.UtcNow - _addressesRead > AddressLifetime)
                {
                    _addresses = new HashSet<IPAddress>(AdapterAddresses());
                    _addressesRead = DateTime.UtcNow;
                }
                return _addresses.Contains(address);
            }
        }

        /// <summary>A random network ID, never 0.</summary>
        public static ulong RandomId()
        {
            var bytes = new byte[8];
            using (var random = RandomNumberGenerator.Create())
                random.GetBytes(bytes);
            return BitConverter.ToUInt64(bytes, 0) | 1;
        }
    }
}
