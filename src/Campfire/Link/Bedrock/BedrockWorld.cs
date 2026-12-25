using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

namespace Campfire.Link.Bedrock
{
    /// <summary>What a Bedrock Edition world says about itself in the game's LAN list.</summary>
    internal sealed class BedrockWorld
    {
        /// <summary>Largest world description passed on.</summary>
        public const int MaxSize = 4096;

        private const byte OldestFormat = 1;

        /// <summary>Up to this format, texts have a length of one byte and numbers have four bytes.</summary>
        private const byte LastFixedFormat = 3;

        /// <summary>Up to this format, texts have a length of one byte.</summary>
        private const byte LastShortTextFormat = 4;

        /// <summary>From this format on, the description names the game version.</summary>
        private const byte VersionedFormat = 7;

        private const int MaxText = 1024;

        private static readonly Regex FormatCode = new Regex("§.", RegexOptions.CultureInvariant);

        private BedrockWorld(string version, string name, int players, int maxPlayers)
        {
            Version = version;
            Name = name;
            Players = players;
            MaxPlayers = maxPlayers;
        }

        /// <summary>The game version, such as "1.26.71", or an empty text when the game does not tell it.</summary>
        public string Version { get; }

        /// <summary>The world name without color codes.</summary>
        public string Name { get; }

        public int Players { get; }

        public int MaxPlayers { get; }

        /// <summary>Reads a world description; returns <c>null</c> for an unknown format.</summary>
        public static BedrockWorld Parse(byte[] data)
        {
            if (ClassicPacket.IsWorldData(data))
                return ParseClassic(ClassicPacket.Fields(data));
            try
            {
                using (var reader = new BinaryReader(new MemoryStream(data)))
                {
                    byte format = reader.ReadByte();
                    if (format < OldestFormat || format > VersionedFormat)
                        return null;
                    SkipToName(reader, format, out string version);
                    string name = ReadString(reader, format);
                    if (format <= LastFixedFormat)
                        reader.ReadInt32();
                    else if (format < VersionedFormat)
                        ReadInt(reader);
                    int players = format < VersionedFormat ? reader.ReadInt32() : ReadInt(reader);
                    int maxPlayers = format < VersionedFormat ? reader.ReadInt32() : ReadInt(reader);
                    return new BedrockWorld(Plain(version), Plain(name), Math.Max(0, players), Math.Max(0, maxPlayers));
                }
            }
            catch (Exception ex) when (ex is IOException || ex is FormatException)
            {
                return null;
            }
        }

        /// <summary>A copy of a world description with another world name; unknown formats stay unchanged.</summary>
        public static byte[] WithName(byte[] data, string name)
        {
            if (Parse(data) == null)
                return data;
            if (ClassicPacket.IsWorldData(data))
            {
                var fields = ClassicPacket.Fields(data);
                fields[fields.Count > ClassicPacket.NameField ? ClassicPacket.NameField : ClassicPacket.OwnerField] = name;
                return ClassicPacket.FromFields(fields);
            }
            using (var source = new MemoryStream(data))
            using (var reader = new BinaryReader(source))
            using (var result = new MemoryStream())
            {
                byte format = reader.ReadByte();
                SkipToName(reader, format, out _);
                result.Write(data, 0, (int)source.Position);
                ReadString(reader, format);
                byte[] text = Encoding.UTF8.GetBytes(name);
                WriteUnsigned(result, (uint)text.Length, format);
                result.Write(text, 0, text.Length);
                result.Write(data, (int)source.Position, data.Length - (int)source.Position);
                return result.ToArray();
            }
        }

        /// <summary>A copy of the description of a game that takes players directly, with another port.</summary>
        public static byte[] WithPort(byte[] data, int port)
        {
            var fields = ClassicPacket.Fields(data);
            if (fields.Count <= ClassicPacket.PortField)
                return data;
            fields[ClassicPacket.PortField] = port.ToString(CultureInfo.InvariantCulture);
            return ClassicPacket.FromFields(fields);
        }

        /// <summary>The text on one line without color codes.</summary>
        public static string Plain(string text)
        {
            return FormatCode.Replace(text ?? "", "").Replace("§", "").Replace('\r', ' ').Replace('\n', ' ').Replace('\t', ' ').Trim();
        }

        private static BedrockWorld ParseClassic(List<string> fields)
        {
            if (fields.Count <= ClassicPacket.MaxPlayersField)
                return null;
            string name = Plain(fields.ElementAtOrDefault(ClassicPacket.NameField));
            int.TryParse(fields[ClassicPacket.PlayersField], out int players);
            int.TryParse(fields[ClassicPacket.MaxPlayersField], out int maxPlayers);
            return new BedrockWorld(Plain(fields[ClassicPacket.VersionField]), name.Length > 0 ? name : Plain(fields[ClassicPacket.OwnerField]),
                Math.Max(0, players), Math.Max(0, maxPlayers));
        }

        /// <summary>Reads what stands between the format and the world name.</summary>
        private static void SkipToName(BinaryReader reader, byte format, out string version)
        {
            ReadString(reader, format);
            version = "";
            if (format < VersionedFormat)
                return;
            ReadInt(reader);
            version = ReadString(reader, format);
        }

        private static string ReadString(BinaryReader reader, byte format)
        {
            uint length = format <= LastShortTextFormat ? reader.ReadByte() : ReadUnsigned(reader);
            if (length > MaxText)
                throw new FormatException();
            byte[] text = reader.ReadBytes((int)length);
            if (text.Length != length)
                throw new EndOfStreamException();
            return Encoding.UTF8.GetString(text);
        }

        private static int ReadInt(BinaryReader reader)
        {
            uint value = ReadUnsigned(reader);
            return (int)(value >> 1) ^ -(int)(value & 1);
        }

        private static uint ReadUnsigned(BinaryReader reader)
        {
            uint value = 0;
            for (int shift = 0; shift < 35; shift += 7)
            {
                byte part = reader.ReadByte();
                value |= (uint)(part & 0x7F) << shift;
                if ((part & 0x80) == 0)
                    return value;
            }
            throw new FormatException();
        }

        private static void WriteUnsigned(Stream target, uint value, byte format)
        {
            for (; value > 0x7F && format > LastShortTextFormat; value >>= 7)
                target.WriteByte((byte)(value | 0x80));
            target.WriteByte((byte)value);
        }
    }
}
