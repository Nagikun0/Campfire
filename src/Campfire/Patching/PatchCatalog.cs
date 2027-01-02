using System.Collections.Generic;
using Campfire.Patching.Patches;
using dnlib.DotNet;

namespace Campfire.Patching
{
    /// <summary>
    /// All patches Campfire applies, in application order.
    /// </summary>
    internal static class PatchCatalog
    {
        private static readonly UpdateBlockPatch UpdateBlock = new UpdateBlockPatch();

        public static IReadOnlyList<Patch> SharedPolicy { get; } = new Patch[]
        {
            new DownloadPolicyPatch(),
            UpdateBlock,
        };

        public static IReadOnlyList<Patch> Legacy { get; } = new Patch[]
        {
            new DownloadEntryPatch(),
            new VersionListPatch(),
            new ModpackPickerPatch(),
            new ModpackDispatchPatch(),
            new ModpackDetailPatch(),
            new ModifyVersionPatch(),
            UpdateBlock,
        };

        public static IReadOnlyList<Patch> For(ModuleDef module)
        {
            return DownloadPolicyPatch.UsesSharedPolicy(module) ? SharedPolicy : Legacy;
        }
    }
}
