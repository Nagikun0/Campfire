using System;
using System.IO;
using System.Linq;
using System.Reflection;

if (args.Length < 2)
    throw new ArgumentException("Supply a Campfire release and at least one unmodified, repairable PCL build.");

var app = Assembly.LoadFrom(Path.GetFullPath(args[0]));

void CheckStatus(string type, string action, string path, string expected)
{
    var target = app.GetType("Campfire.Launcher." + type, throwOnError: true);
    var method = target.GetMethod(action, new[] { typeof(string) });
    var report = method.Invoke(null, new object[] { path });
    string status = report.GetType().GetProperty("Status").GetValue(report).ToString();
    if (status != expected)
        throw new InvalidOperationException($"{action} returned {status}, expected {expected}.");
}

foreach (string file in args.Skip(1))
{
    byte[] original = File.ReadAllBytes(file);
    var temp = Directory.CreateTempSubdirectory();
    try
    {
        string path = Path.Combine(temp.FullName, "launcher.exe");
        File.WriteAllBytes(path, original);
        CheckStatus("LauncherInspector", "Inspect", path, "Blocked");
        CheckStatus("LauncherFixer", "Fix", path, "Patched");
        CheckStatus("LauncherInspector", "Inspect", path, "Patched");
        if (!File.ReadAllBytes(path + ".bak").SequenceEqual(original) || File.ReadAllBytes(path).SequenceEqual(original))
            throw new InvalidOperationException("Expected a changed launcher and an exact backup.");

        CheckStatus("LauncherFixer", "Restore", path, "Blocked");
        if (File.Exists(path + ".bak") || !File.ReadAllBytes(path).SequenceEqual(original))
            throw new InvalidOperationException("Restore did not recover the original file.");
        Console.WriteLine($"PASS {Path.GetFileName(file)}");
    }
    finally
    {
        temp.Delete(recursive: true);
    }
}
