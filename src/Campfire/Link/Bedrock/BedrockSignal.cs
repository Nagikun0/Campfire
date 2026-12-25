using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Net;
using System.Net.Sockets;

namespace Campfire.Link.Bedrock
{
    /// <summary>One signaling message of the game: "TYPE connectionId data".</summary>
    internal sealed class BedrockSignal
    {
        public const string Offer = "CONNECTREQUEST";
        public const string Answer = "CONNECTRESPONSE";
        public const string Candidate = "CANDIDATEADD";
        public const string Error = "CONNECTERROR";

        private static readonly string[] Types = { Offer, Answer, Candidate, Error };

        public BedrockSignal(string type, ulong connectionId, string data)
        {
            Type = type;
            ConnectionId = connectionId;
            Data = data;
        }

        public string Type { get; }

        public ulong ConnectionId { get; }

        public string Data { get; }

        /// <summary>Reads a message; returns <c>null</c> for an unknown type or a malformed text.</summary>
        public static BedrockSignal Parse(string text)
        {
            string[] parts = text.Split(new[] { ' ' }, 3);
            return parts.Length == 3 && Types.Contains(parts[0])
                && ulong.TryParse(parts[1], NumberStyles.None, CultureInfo.InvariantCulture, out ulong id)
                ? new BedrockSignal(parts[0], id, parts[2])
                : null;
        }

        public override string ToString()
        {
            return Type + " " + ConnectionId.ToString(CultureInfo.InvariantCulture) + " " + Data;
        }

        /// <summary>A short form for the log without keys or addresses.</summary>
        public static string Describe(string text)
        {
            var signal = Parse(text);
            if (signal == null)
                return "unknown text";
            return signal.Type + " " + signal.ConnectionId.ToString(CultureInfo.InvariantCulture)
                   + (signal.Type == Error ? " (code " + signal.Data + ")" : "");
        }
    }

    /// <summary>Reads and changes the connection addresses in session descriptions.</summary>
    internal static class SessionDescription
    {
        private const string CandidateLine = "a=candidate:";
        private const string EndLine = "a=end-of-candidates";
        private const string UfragLine = "a=ice-ufrag:";

        /// <summary>The name the sender's connection checks are addressed to, or <c>null</c> when there is none.</summary>
        public static string Ufrag(string description)
        {
            return Lines(description).Where(l => l.StartsWith(UfragLine, StringComparison.Ordinal))
                .Select(l => l.Substring(UfragLine.Length).Trim()).FirstOrDefault(u => u.Length > 0);
        }

        public static List<string> Candidates(string description)
        {
            return Lines(description).Where(l => l.StartsWith(CandidateLine, StringComparison.Ordinal)).Select(l => l.Substring(2)).ToList();
        }

        /// <summary>The description without any connection address.</summary>
        public static string WithoutCandidates(string description)
        {
            return string.Concat(Lines(description)
                .Where(l => !l.StartsWith(CandidateLine, StringComparison.Ordinal) && l != EndLine)
                .Select(l => l + "\r\n"));
        }

        /// <summary>The IPv4 address of a UDP candidate, or <c>null</c> for any other candidate.</summary>
        public static IPEndPoint ParseCandidate(string candidate)
        {
            string[] parts = candidate.Split(' ');
            return parts.Length >= 8 && parts[2].Equals("udp", StringComparison.OrdinalIgnoreCase)
                && IPAddress.TryParse(parts[4], out var address) && address.AddressFamily == AddressFamily.InterNetwork
                && ushort.TryParse(parts[5], NumberStyles.None, CultureInfo.InvariantCulture, out ushort port) && port > 0
                ? new IPEndPoint(address, port)
                : null;
        }

        /// <summary>Candidates for a UDP port of this computer, one for every adapter address.</summary>
        public static IEnumerable<string> LocalCandidates(int port, string ufrag)
        {
            int index = 0;
            foreach (var address in BedrockUdp.AdapterAddresses())
            {
                index++;
                long priority = (126L << 24) | ((long)(65535 - index) << 8) | 255;
                yield return string.Format(CultureInfo.InvariantCulture,
                    "candidate:{0} 1 udp {1} {2} {3} typ host generation 0 ufrag {4} network-id {0} network-cost 10",
                    index, priority, address, port, ufrag);
            }
        }

        private static IEnumerable<string> Lines(string description)
        {
            return description.Split('\n').Select(l => l.TrimEnd('\r')).Where(l => l.Length > 0);
        }
    }
}
