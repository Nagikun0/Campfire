using System;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text;

namespace Campfire.Link.Bedrock
{
    internal enum DiscoveryType : ushort
    {
        Request = 0,
        Response = 1,
        Message = 2,
        Reliable = 3,
        Acknowledgement = 4,
    }

    /// <summary>
    /// One packet of the game's LAN discovery port: an HMAC-SHA256 of the payload followed by the payload in AES-ECB.
    /// The payload is a length, the type, the sender's network ID, the discovery version and the body.
    /// </summary>
    internal sealed class DiscoveryPacket
    {
        /// <summary>UDP port of the discovery inside the game.</summary>
        public const int GamePort = 7551;

        /// <summary>Discovery version written in every packet; reliable packets need 1 or later.</summary>
        private const ulong Version = 1;

        /// <summary>Largest text length a message declares. Longer text still follows in full.</summary>
        private const int MaxDeclaredText = 1140;

        private const int HeaderSize = 20;
        private const int HashSize = 32;

        private static readonly byte[] Key = CreateKey();

        public DiscoveryType Type { get; private set; }

        /// <summary>Network ID of the sender.</summary>
        public ulong Sender { get; private set; }

        /// <summary>Discovery version of the sender; 0 for games that do not know reliable packets.</summary>
        public ulong SenderVersion { get; private set; }

        /// <summary>Network ID the packet is meant for; 0 in requests and responses.</summary>
        public ulong Recipient { get; private set; }

        /// <summary>Random number a sender keeps for all of its reliable packets.</summary>
        public ulong Nonce { get; private set; }

        /// <summary>Number of a reliable packet, counted from 1.</summary>
        public ulong Sequence { get; private set; }

        /// <summary>Signaling text of a message or reliable packet.</summary>
        public string Text { get; private set; }

        /// <summary>World description of a response.</summary>
        public byte[] WorldData { get; private set; }

        public static byte[] Request(ulong sender)
        {
            return Seal(Payload(DiscoveryType.Request, sender, new byte[0]));
        }

        public static byte[] Response(ulong sender, byte[] worldData)
        {
            byte[] hex = Encoding.ASCII.GetBytes(string.Concat(worldData.Select(b => b.ToString("x2"))));
            return Seal(Payload(DiscoveryType.Response, sender, Body(w =>
            {
                w.Write((uint)hex.Length);
                w.Write(hex);
            })));
        }

        public static byte[] Message(ulong sender, ulong recipient, string text)
        {
            return Seal(MessagePayload(sender, recipient, text));
        }

        public static byte[] Reliable(ulong sender, ulong recipient, ulong nonce, ulong sequence, string text)
        {
            return Seal(Payload(DiscoveryType.Reliable, sender, Body(w =>
            {
                w.Write(recipient);
                w.Write(nonce);
                w.Write(sequence);
                w.Write(MessagePayload(sender, recipient, text));
            })));
        }

        public static byte[] Acknowledgement(ulong sender, DiscoveryPacket reliable)
        {
            return Seal(Payload(DiscoveryType.Acknowledgement, sender, Body(w =>
            {
                w.Write(reliable.Sender);
                w.Write(reliable.Nonce);
                w.Write(reliable.Sequence);
            })));
        }

        /// <summary>Reads a datagram; returns <c>null</c> when it is not a valid discovery packet.</summary>
        public static DiscoveryPacket Parse(byte[] data, int length)
        {
            if (length < HashSize + 16 || (length - HashSize) % 16 != 0)
                return null;
            try
            {
                byte[] payload;
                using (var aes = CreateCipher())
                using (var decryptor = aes.CreateDecryptor())
                    payload = decryptor.TransformFinalBlock(data, HashSize, length - HashSize);
                using (var hmac = new HMACSHA256(Key))
                {
                    byte[] hash = hmac.ComputeHash(payload);
                    int difference = 0;
                    for (int i = 0; i < HashSize; i++)
                        difference |= hash[i] ^ data[i];
                    if (difference != 0)
                        return null;
                }
                using (var reader = new BinaryReader(new MemoryStream(payload)))
                    return Read(reader);
            }
            catch (Exception e) when (e is CryptographicException || e is IOException || e is FormatException)
            {
                return null;
            }
        }

        private static DiscoveryPacket Read(BinaryReader reader)
        {
            var packet = ReadHeader(reader);
            switch (packet.Type)
            {
                case DiscoveryType.Request:
                    return packet;
                case DiscoveryType.Response:
                    reader.ReadUInt32();
                    packet.WorldData = FromHex(Encoding.ASCII.GetString(ReadRest(reader)));
                    return packet;
                case DiscoveryType.Message:
                    ReadMessage(reader, packet);
                    return packet;
                case DiscoveryType.Reliable:
                    ulong recipient = reader.ReadUInt64();
                    packet.Nonce = reader.ReadUInt64();
                    packet.Sequence = reader.ReadUInt64();
                    var inner = ReadHeader(reader);
                    if (inner.Type != DiscoveryType.Message || inner.Sender != packet.Sender)
                        return null;
                    ReadMessage(reader, packet);
                    return packet.Recipient == recipient ? packet : null;
                case DiscoveryType.Acknowledgement:
                    packet.Recipient = reader.ReadUInt64();
                    packet.Nonce = reader.ReadUInt64();
                    packet.Sequence = reader.ReadUInt64();
                    return packet;
                default:
                    return null;
            }
        }

        private static DiscoveryPacket ReadHeader(BinaryReader reader)
        {
            reader.ReadUInt16();
            return new DiscoveryPacket
            {
                Type = (DiscoveryType)reader.ReadUInt16(),
                Sender = reader.ReadUInt64(),
                SenderVersion = reader.ReadUInt64(),
            };
        }

        private static void ReadMessage(BinaryReader reader, DiscoveryPacket packet)
        {
            packet.Recipient = reader.ReadUInt64();
            reader.ReadUInt32();
            packet.Text = Encoding.UTF8.GetString(ReadRest(reader));
        }

        private static byte[] ReadRest(BinaryReader reader)
        {
            return reader.ReadBytes((int)(reader.BaseStream.Length - reader.BaseStream.Position));
        }

        private static byte[] MessagePayload(ulong sender, ulong recipient, string text)
        {
            byte[] bytes = Encoding.UTF8.GetBytes(text);
            int declared = Math.Min(bytes.Length, MaxDeclaredText);
            byte[] body = Body(w =>
            {
                w.Write(recipient);
                w.Write((uint)declared);
                w.Write(bytes);
            });
            return Payload(DiscoveryType.Message, sender, body, HeaderSize + 12 + declared);
        }

        private static byte[] Payload(DiscoveryType type, ulong sender, byte[] body, int? declaredLength = null)
        {
            return Body(w =>
            {
                w.Write((ushort)(declaredLength ?? HeaderSize + body.Length));
                w.Write((ushort)type);
                w.Write(sender);
                w.Write(Version);
                w.Write(body);
            });
        }

        private static byte[] Body(Action<BinaryWriter> write)
        {
            using (var stream = new MemoryStream())
            using (var writer = new BinaryWriter(stream))
            {
                write(writer);
                writer.Flush();
                return stream.ToArray();
            }
        }

        private static byte[] Seal(byte[] payload)
        {
            using (var hmac = new HMACSHA256(Key))
            using (var aes = CreateCipher())
            using (var encryptor = aes.CreateEncryptor())
                return hmac.ComputeHash(payload).Concat(encryptor.TransformFinalBlock(payload, 0, payload.Length)).ToArray();
        }

        private static Aes CreateCipher()
        {
            var aes = Aes.Create();
            aes.Mode = CipherMode.ECB;
            aes.Padding = PaddingMode.PKCS7;
            aes.Key = Key;
            return aes;
        }

        private static byte[] CreateKey()
        {
            using (var sha = SHA256.Create())
                return sha.ComputeHash(BitConverter.GetBytes(0xDEADBEEFUL));
        }

        private static byte[] FromHex(string hex)
        {
            if (hex.Length % 2 != 0)
                throw new FormatException();
            var bytes = new byte[hex.Length / 2];
            for (int i = 0; i < bytes.Length; i++)
                bytes[i] = Convert.ToByte(hex.Substring(i * 2, 2), 16);
            return bytes;
        }
    }
}
