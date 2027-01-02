using dnlib.DotNet;
using dnlib.DotNet.Emit;

namespace Campfire.Patching.Patches
{
    /// <summary>Restores the local download and modpack controls shared by PCL 2.100.</summary>
    internal sealed class DownloadPolicyPatch : Patch
    {
        private const string DownloadType = "PCL.ModDownload";
        private const string Getter = "get_CanDownloadMc";

        protected override string TextKey => "DownloadPolicy";

        public static bool UsesSharedPolicy(ModuleDef module)
        {
            // A missing or renamed getter on 2.100 must not fall back to the legacy patches.
            var version = module.Assembly.Version;
            return (version.Major == 2 && version.Minor == 100)
                || ModuleQuery.FindType(module, DownloadType)?.FindMethod(Getter) != null;
        }

        protected override MethodDef FindTarget(ModuleDef module)
        {
            return ModuleQuery.FindMethod(module, DownloadType, Getter, 0);
        }

        protected override PatchState GetState(ModuleDef module, MethodDef target)
        {
            if (!target.IsStatic || target.ReturnType.ElementType != ElementType.Boolean
                || target.Body.HasExceptionHandlers)
                return PatchState.NotFound;

            var il = target.Body.Instructions;
            if (il.Count == 2 && il[0].OpCode == OpCodes.Ldc_I4_1 && il[1].OpCode == OpCodes.Ret)
                return PatchState.Applied;

            // Only accept the known short-circuit expression. Leave unfamiliar builds untouched.
            bool known = il.Count == 8
                && DeveloperKeyGate.IsCheck(il[0])
                && (il[1].OpCode == OpCodes.Brtrue_S || il[1].OpCode == OpCodes.Brtrue)
                && il[1].Operand == il[6]
                && ModuleQuery.IsLdstr(il[2], "HintBuy")
                && il[3].OpCode == OpCodes.Ldnull
                && ModuleQuery.IsCallTo(il[4], "PCL.Settings", "Get")
                && il[5].OpCode == OpCodes.Ret
                && il[6].OpCode == OpCodes.Ldc_I4_1
                && il[7].OpCode == OpCodes.Ret;
            return known ? PatchState.Pending : PatchState.NotFound;
        }

        protected override void Apply(ModuleDef module, MethodDef target)
        {
            IlEditor.ReplaceBody(target.Body, new[]
            {
                Instruction.Create(OpCodes.Ldc_I4_1),
                Instruction.Create(OpCodes.Ret),
            });
        }
    }
}
