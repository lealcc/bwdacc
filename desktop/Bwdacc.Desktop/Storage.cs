using System.IO;
using System.Reflection;
using System.Text.Json;

namespace Bwdacc.Desktop;

public static class Data
{
    public static readonly JsonSerializerOptions Json = new() { PropertyNameCaseInsensitive = true, WriteIndented = true };
    public static byte[] Resource(string suffix)
    {
        var assembly = Assembly.GetExecutingAssembly();
        var name = assembly.GetManifestResourceNames().Single(n => n.EndsWith(suffix, StringComparison.Ordinal));
        using var stream = assembly.GetManifestResourceStream(name)!;
        using var output = new MemoryStream(); stream.CopyTo(output); return output.ToArray();
    }
    public static T Read<T>(string path) => JsonSerializer.Deserialize<T>(File.ReadAllBytes(path), Json)!;
    public static void Save<T>(string path, T value)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var temp = path + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try { File.WriteAllBytes(temp, JsonSerializer.SerializeToUtf8Bytes(value, Json));
            if (File.Exists(path)) File.Replace(temp, path, null); else File.Move(temp, path);
        } finally { if (File.Exists(temp)) File.Delete(temp); }
    }
    public static string Size(long bytes) => bytes >= 1L << 30 ? $"{bytes / (double)(1L << 30):0.0} GB" : $"{bytes / 1048576d:0.0} MB";
}

public static class Paths
{
    public const string Identity = "bwdacc-commercial-runtime-v1";
    public static string SettingsRoot => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "bwdacc-commercial");
    public static string DefaultRoot => Path.Combine(SettingsRoot, "runtime");
    public static string Under(string root, string relative)
    {
        if (string.IsNullOrWhiteSpace(relative) || Path.IsPathRooted(relative)) throw new IOException("Caminho relativo inválido.");
        var parts = relative.Replace('\\', '/').Split('/');
        foreach (var p in parts)
        {
            if (p is "" or "." or ".." || p.EndsWith('.') || p.EndsWith(' ') || p.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0)
                throw new IOException("Caminho inválido no pacote.");
            var name = p.Split('.')[0].ToUpperInvariant();
            if (name is "CON" or "PRN" or "AUX" or "NUL" || (name.Length == 4 && (name.StartsWith("COM") || name.StartsWith("LPT")) && char.IsDigit(name[3])))
                throw new IOException("Nome reservado no pacote.");
        }
        var fullRoot = Path.GetFullPath(root).TrimEnd(Path.DirectorySeparatorChar);
        var result = Path.GetFullPath(Path.Combine(fullRoot, Path.Combine(parts)));
        if (!result.StartsWith(fullRoot + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase)) throw new IOException("Caminho fora da instalação.");
        NoLinks(result); return result;
    }
    public static void NoLinks(string path)
    {
        for (var item = new DirectoryInfo(Path.GetFullPath(path)); item != null; item = item.Parent)
            if ((Directory.Exists(item.FullName) || File.Exists(item.FullName)) && (File.GetAttributes(item.FullName) & FileAttributes.ReparsePoint) != 0)
                throw new IOException("Escolha uma pasta local sem links ou junções.");
    }
    public static void PrepareRoot(string root)
    {
        root = Path.GetFullPath(root); NoLinks(root);
        if (root.StartsWith("\\\\") || root.TrimEnd('\\') == Path.GetPathRoot(root)?.TrimEnd('\\')) throw new IOException("Escolha uma subpasta em disco local.");
        var marker = Path.Combine(root, ".bwdacc-runtime");
        if (File.Exists(marker)) { AssertRoot(root); return; }
        if (Directory.Exists(root) && Directory.EnumerateFileSystemEntries(root).Any()) throw new IOException("A pasta precisa estar vazia. Sua instalação existente será preservada.");
        Directory.CreateDirectory(root); File.WriteAllText(marker, Identity);
    }
    public static void AssertRoot(string root)
    {
        NoLinks(root);
        if (!File.Exists(Path.Combine(root, ".bwdacc-runtime")) || File.ReadAllText(Path.Combine(root, ".bwdacc-runtime")) != Identity)
            throw new IOException("Esta pasta não é uma instalação gerenciada pelo bwdacc.");
    }
}
