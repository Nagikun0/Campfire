using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// Several ways through the tunnel that carry one game connection. A quick series of packets is spread over all
    /// of them, a few packets each; single packets keep to one.
    /// </summary>
    internal sealed class TunnelLanes<T>
    {
        /// <summary>Number of lanes a player opens for one connection.</summary>
        public const int Count = 8;

        /// <summary>Packets that follow each other on one lane before the next one is used.</summary>
        private const int Series = 5;

        /// <summary>Packets further apart than this do not belong to one series.</summary>
        private static readonly long SeriesGap = Stopwatch.Frequency / 200;

        private readonly object _gate = new object();
        private readonly List<T> _lanes = new List<T>();
        private int _current;
        private int _used;
        private long _last;

        /// <summary>Adds a lane; <c>false</c> when it is known or there are enough.</summary>
        public bool Add(T lane)
        {
            lock (_gate)
            {
                if (_lanes.Count >= Count || _lanes.Contains(lane))
                    return false;
                _lanes.Add(lane);
                return true;
            }
        }

        public IReadOnlyList<T> All()
        {
            lock (_gate)
                return _lanes.ToList();
        }

        /// <summary>The lane for the next packet, or the default value while there is none.</summary>
        public T Next()
        {
            lock (_gate)
            {
                if (_lanes.Count == 0)
                    return default(T);
                long now = Stopwatch.GetTimestamp();
                if (now - _last > SeriesGap)
                    _used = 0;
                _last = now;
                if (++_used > Series)
                {
                    _used = 1;
                    _current++;
                }
                _current %= _lanes.Count;
                return _lanes[_current];
            }
        }
    }
}
