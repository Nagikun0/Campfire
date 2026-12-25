using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// Pings and answers of games that take players directly at a UDP port, without the discovery port. The answer
    /// carries the world description as text with fields separated by semicolons.
    /// </summary>
    internal static class ClassicPacket
    {
        /// <summary>UDP port that such a game looks for LAN worlds at.</summary>
        public const int GamePort = 19132;

        /// <summary>Field numbers of the world description.</summary>
        public const int OwnerField = 1, VersionField = 3, PlayersField = 4, MaxPlayersField = 5, IdField = 6, NameField = 7, PortField = 10;

        private const byte PingType = 0x01;
        private const byte FirstRequestType = 0x05;
        private const byte SecondRequestType = 0x07;
        private const byte PongType = 0x1C;

        private const int TimeSize = 8;
        private const int PingSize = 1 + TimeSize + 16;
        private const int PongHeaderSize = 1 + TimeSize + 8 + 16 + 2;

        private static readonly byte[] Magic =
        {
            0x00, 0xFF, 0xFF, 0x00, 0xFE, 0xFE, 0xFE, 0xFE, 0xFD, 0xFD, 0xFD, 0xFD, 0x12, 0x34, 0x56, 0x78,
        };

        private static readonly byte[] Edition = Encoding.ASCII.GetBytes("MCPE;");

        public static byte[] Ping(ulong time, ulong sender)
        {
            return new[] { PingType }.Concat(BigEndian(time)).Concat(Magic).Concat(BigEndian(sender)).ToArray();
        }

        public static bool IsPing(byte[] data, int length)
        {
            return length >= PingSize && data[0] == PingType && HasMagic(data, length, 1 + TimeSize);
        }

        /// <summary>The answer to <paramref name="ping"/>, or an answer nobody asked for when it is <c>null</c>.</summary>
        public static byte[] Pong(byte[] ping, byte[] worldData)
        {
            var time = ping == null ? new byte[TimeSize] : ping.Skip(1).Take(TimeSize);
            string id = Fields(worldData).ElementAtOrDefault(IdField);
            ulong sender = ulong.TryParse(id, out ulong number) ? number : long.TryParse(id, out long signed) ? (ulong)signed : 1;
            return new[] { PongType }.Concat(time).Concat(BigEndian(sender)).Concat(Magic)
                .Concat(new[] { (byte)(worldData.Length >> 8), (byte)worldData.Length }).Concat(worldData).ToArray();
        }

        /// <summary>The world description in an answer; <c>null</c> for other packets and while no world is open.</summary>
        public static byte[] WorldData(byte[] data, int length)
        {
            if (length < PongHeaderSize || data[0] != PongType || !HasMagic(data, length, PongHeaderSize - 2 - Magic.Length))
                return null;
            int size = Math.Min((data[PongHeaderSize - 2] << 8) | data[PongHeaderSize - 1], length - PongHeaderSize);
            var world = new byte[size];
            Buffer.BlockCopy(data, PongHeaderSize, world, 0, size);
            return IsWorldData(world) ? world : null;
        }

        /// <summary>Whether a world description belongs to a game that takes players directly.</summary>
        public static bool IsWorldData(byte[] data)
        {
            return data.Length > Edition.Length && data.Take(Edition.Length).SequenceEqual(Edition);
        }

        /// <summary>Whether the packet asks to open a connection.</summary>
        public static bool IsConnectRequest(byte[] data, int length)
        {
            return length > 0 && (data[0] == FirstRequestType || data[0] == SecondRequestType) && HasMagic(data, length, 1);
        }

        /// <summary>The fields of a world description, without the backslashes that protect semicolons in names.</summary>
        public static List<string> Fields(byte[] worldData)
        {
            var fields = new List<string>();
            var field = new StringBuilder();
            string text = Encoding.UTF8.GetString(worldData);
            for (int i = 0; i < text.Length; i++)
            {
                if (text[i] == '\\' && i + 1 < text.Length && text[i + 1] == ';')
                    field.Append(text[++i]);
                else if (text[i] == ';')
                {
                    fields.Add(field.ToString());
                    field.Clear();
                }
                else
                    field.Append(text[i]);
            }
            fields.Add(field.ToString());
            return fields;
        }

        public static byte[] FromFields(IEnumerable<string> fields)
        {
            return Encoding.UTF8.GetBytes(string.Join(";", fields.Select(f => f.Replace(";", "\\;"))));
        }

        private static bool HasMagic(byte[] data, int length, int offset)
        {
            if (length < offset + Magic.Length)
                return false;
            for (int i = 0; i < Magic.Length; i++)
            {
                if (data[offset + i] != Magic[i])
                    return false;
            }
            return true;
        }

        private static byte[] BigEndian(ulong value)
        {
            var bytes = new byte[8];
            for (int i = 0; i < 8; i++)
                bytes[7 - i] = (byte)(value >> (8 * i));
            return bytes;
        }
    }
}
