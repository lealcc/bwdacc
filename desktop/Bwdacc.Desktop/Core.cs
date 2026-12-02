using System.IO;
using System.Reflection;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Diagnostics;
using System.Globalization;

namespace Bwdacc.Desktop;

public sealed record Artifact(string Url, string Sha256, long Bytes);
public sealed record SourcePackage(string Id, string Url, string Sha256, long Bytes, string Destination, string Revision);
public sealed record RuntimeManifest(int Schema, string Release, string Python, Artifact Uv, SourcePackage[] Packages, string TorchIndex, int MinDriverMajor)
{
    public static RuntimeManifest Load() => JsonSerializer.Deserialize<RuntimeManifest>(Data.Resource("runtime.json"), Data.Json)!;
}
public sealed record RuntimeState(string Active, string? Previous);
public sealed record DesktopSettings(string Root, string Backend = "managed", string ExternalUrl = "http://127.0.0.1:8188", int SetupStep = 0, bool SetupComplete = false);
public sealed record Gpu(string Name, long MemoryMb, string Driver, int Index, string ComputeCapability = "")
{
    public string Profile => MemoryMb > 25 * 1024 ? "24plus" : MemoryMb >= 23 * 1024 ? "24" : MemoryMb >= 15 * 1024 ? "16" : "8";
    public bool Supported => MemoryMb >= 8 * 1024 - 256 && int.TryParse(Driver.Split('.')[0], out var major) && major >= RuntimeManifest.Load().MinDriverMajor && double.TryParse(ComputeCapability, NumberStyles.Number, CultureInfo.InvariantCulture, out var capability) && capability >= 7.5;
    public string Summary => $"{Name} · {MemoryMb / 1024d:0.#} GB · driver {Driver}";
}
public static class Hardware
{
    public static async Task<List<Gpu>> DetectAsync()
    {
        var system = Environment.GetFolderPath(Environment.SpecialFolder.System);
        var candidate = new[] { Path.Combine(system, "nvidia-smi.exe"), Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "NVIDIA Corporation", "NVSMI", "nvidia-smi.exe") }.FirstOrDefault(File.Exists);
        if (candidate == null) return [];
        try {
            var result = await Processes.RunAsync(candidate, ["--query-gpu=index,name,memory.total,driver_version,compute_cap", "--format=csv,noheader,nounits"], system, null, CancellationToken.None, TimeSpan.FromSeconds(10));
            return result.Split('\n', StringSplitOptions.RemoveEmptyEntries).Select(line => line.Trim().Split(',').Select(x => x.Trim()).ToArray())
                .Where(x => x.Length == 5).Select(x => new Gpu(x[1], long.Parse(x[2], CultureInfo.InvariantCulture), x[3], int.Parse(x[0]), x[4])).ToList();
        } catch { return []; }
    }
}

public sealed class Catalog
{
    public JsonDocument Document { get; } = JsonDocument.Parse(Data.Resource("catalog.json"));
    public List<ModelChoice> Choices(string profile, string root)
    {
        var result = new List<ModelChoice>(); var all = Document.RootElement;
        foreach (var wf in all.GetProperty("workflows").EnumerateArray())
        {
            var p = wf.GetProperty("profiles").GetProperty(profile);
            var available = p.GetProperty("status").GetString() == "available";
            var entries = new List<ModelFile>();
            if (available) foreach (var key in p.GetProperty("model_dependencies").EnumerateArray())
            {
                var m = all.GetProperty("models").GetProperty(key.GetString()!);
                entries.Add(new(m.GetProperty("destination").GetString()!, m.GetProperty("url").GetString()!, m.GetProperty("sha256").GetString()!, m.GetProperty("bytes").GetInt64(), m.TryGetProperty("gated", out var g) && g.GetBoolean()));
            }
            result.Add(new(wf.GetProperty("name").GetString()!, wf.GetProperty("family").GetString()!, available,
                available ? "" : p.GetProperty("reason").GetString()!, entries));
        }
        using var visual = JsonDocument.Parse(Data.Resource("visual-models.json"));
        var model = visual.RootElement;
        result.Add(new(model.GetProperty("name").GetString()!, "vision", true, "",
            model.GetProperty("files").EnumerateArray().Select(f => new ModelFile(f.GetProperty("destination").GetString()!,
                f.GetProperty("url").GetString()!, f.GetProperty("sha256").GetString()!, f.GetProperty("bytes").GetInt64(), false)).ToList()));
        return result;
    }
}
public sealed record ModelFile(string Destination, string Url, string Sha256, long Bytes, bool Gated);
public sealed record ModelChoice(string Name, string Family, bool Available, string Reason, List<ModelFile> Files)
{
    public long Bytes => Files.Sum(x => x.Bytes);
}
