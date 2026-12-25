using System;
using System.Linq;
using System.Security.Cryptography;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// Tells the host which player and which connection a lane of the tunnel belongs to. Every player gets a random key
    /// over the signaling connection and sends it on every lane together with a number for the connection.
    /// </summary>
    internal static class TunnelKey
    {
        /// <summary>Length of a key in bytes.</summary>
        public const int Size = 16;

        private static readonly byte[] Marker = { 0xCA, 0x4B, 0x45, 0x59 };

        public static byte[] Create()
        {
            var key = new byte[Size];
            using (var random = RandomNumberGenerator.Create())
                random.GetBytes(key);
            return key;
        }

        /// <summary>The tunnel packet that carries <paramref name="key"/> and the number of a connection.</summary>
        public static byte[] Packet(byte[] key, ulong connection)
        {
            return Marker.Concat(key).Concat(BitConverter.GetBytes(connection)).ToArray();
        }

        /// <summary>The key and connection number a tunnel packet carries; a <c>null</c> key for game packets.</summary>
        public static (byte[] Key, ulong Connection) Read(byte[] data, int length)
        {
            return length == Marker.Length + Size + 8 && data.Take(Marker.Length).SequenceEqual(Marker)
                ? (data.Skip(Marker.Length).Take(Size).ToArray(), BitConverter.ToUInt64(data, Marker.Length + Size))
                : (null, 0);
        }
    }
}
