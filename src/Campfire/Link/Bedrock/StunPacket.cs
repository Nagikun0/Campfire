using System.Text;

namespace Campfire.Link.Bedrock
{
    /// <summary>Reads the connectivity checks at the start of a WebRTC connection.</summary>
    internal static class StunPacket
    {
        private const int HeaderSize = 20;
        private const int UsernameAttribute = 0x0006;

        public static bool IsStun(byte[] data, int length)
        {
            return length >= HeaderSize && data[0] < 4
                && data[4] == 0x21 && data[5] == 0x12 && data[6] == 0xA4 && data[7] == 0x42;
        }

        /// <summary>True for a request that expects an answer.</summary>
        public static bool IsRequest(byte[] data)
        {
            return (data[0] & 0x01) == 0 && (data[1] & 0x10) == 0;
        }

        /// <summary>The 96-bit number that a request and its answer share.</summary>
        public static string TransactionId(byte[] data)
        {
            return System.Convert.ToBase64String(data, 8, 12);
        }

        /// <summary>The user name "receiver:sender" of a request, or <c>null</c> when there is none.</summary>
        public static string Username(byte[] data, int length)
        {
            int at = HeaderSize;
            while (at + 4 <= length)
            {
                int type = data[at] << 8 | data[at + 1];
                int size = data[at + 2] << 8 | data[at + 3];
                at += 4;
                if (at + size > length)
                    return null;
                if (type == UsernameAttribute)
                    return Encoding.UTF8.GetString(data, at, size);
                at += (size + 3) & ~3;
            }
            return null;
        }
    }
}
