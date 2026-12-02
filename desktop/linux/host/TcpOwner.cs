using System.Diagnostics;
using System.Text.RegularExpressions;

namespace Bwdacc.Desktop;

internal static class TcpOwner
{
    // ss reports the process behind a listener owned by the current user.
    // Reject wildcard listeners and mixed or unknown owners on the selected port.
    internal static int? Listener(int port, bool loopbackOnly)
    {
        var info = new ProcessStartInfo("/usr/bin/ss") { UseShellExecute = false, RedirectStandardOutput = true };
        foreach (var arg in new[] { "-H", "-ltnp", "sport", "=", $":{port}" }) info.ArgumentList.Add(arg);
        using var process = Process.Start(info)!;
        var rows = process.StandardOutput.ReadToEnd().Split('\n', StringSplitOptions.RemoveEmptyEntries);
        process.WaitForExit();
        int? owner = null;
        bool ipv4 = false;
        foreach (var row in rows)
        {
            var fields = row.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
            if (fields.Length < 6) return null;
            if (fields[3] == $"127.0.0.1:{port}") ipv4 = true;
            else if (fields[3] != $"[::1]:{port}") return null;
            var matches = Regex.Matches(row, @"\bpid=(\d+)");
            if (matches.Count == 0) return null;
            foreach (Match match in matches)
            {
                int id = int.Parse(match.Groups[1].Value);
                if (owner.HasValue && owner != id) return null;
                owner = id;
            }
        }
        return process.ExitCode == 0 && ipv4 ? owner : null;
    }
}
