using System.Collections.Concurrent;
using System.Runtime.InteropServices;
using System.Text.Json;
using Bwdacc.Desktop;

internal static class Program
{
    [DllImport("libc")] private static extern uint geteuid();
    [DllImport("libc")] private static extern uint umask(uint mask);
    private static readonly object output = new();
    private static readonly ConcurrentDictionary<string, TaskCompletionSource<bool>> approvals = new();

    private static void Send(object message)
    {
        lock (output) Console.WriteLine(JsonSerializer.Serialize(message));
    }

    private static async Task<bool> Approve(string name, CancellationToken token)
    {
        var id = Guid.NewGuid().ToString("N");
        var answer = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        approvals[id] = answer;
        try
        {
            Send(new { kind = "approval", id, name });
            return await answer.Task.WaitAsync(token);
        }
        finally { approvals.TryRemove(id, out _); Send(new { kind = "approval-ended", id }); }
    }

    private sealed record Settings(string Url);
    private static async Task<int> Main()
    {
        try
        {
            if (!OperatingSystem.IsLinux()) throw new PlatformNotSupportedException();
            if (geteuid() == 0) throw new IOException("Abra o bwdacc com seu usuário da sessão gráfica.");
            umask(0x3F); // 0077 for all files created by the connector.
            var state = Environment.GetEnvironmentVariable("XDG_STATE_HOME");
            if (string.IsNullOrEmpty(state) || !Path.IsPathFullyQualified(state))
                state = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".local", "state");
            var root = Path.Combine(state, "bwdacc-desktop");
            Paths.NoLinks(root);
            Directory.CreateDirectory(root, UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute);
            File.SetUnixFileMode(root, UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute);
            using var singleInstance = new FileStream(Paths.Under(root, "session.lock"), FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.None);
            var identityDir = Paths.Under(root, "pairing");
            LinuxSecrets.Open(identityDir);
            using var identity = new PairingIdentity(identityDir);
            using var comfy = new ExternalComfy();
            var settingsFile = Paths.Under(root, "comfy.json");
            var url = ExternalComfy.Validate(File.Exists(settingsFile) ? Data.Read<Settings>(settingsFile).Url : "http://127.0.0.1:8188");
            PrivateConnection NewConnection() => new(root, identity, () => comfy.Ready, Approve, backendPort: url.Port);
            var network = NewConnection();
            var nextCheck = DateTime.MinValue;
            try
            {
                async Task Status()
                {
                    await network.RefreshAsync();
                    bool ready = comfy.Ready;
                    if (!ready && network.Enabled && DateTime.UtcNow >= nextCheck)
                    {
                        nextCheck = DateTime.UtcNow.AddSeconds(15);
                        try { await comfy.ConnectAsync(url.AbsoluteUri, default); ready = comfy.Ready; }
                        catch (Exception ex) when (ex is IOException or HttpRequestException or OperationCanceledException or JsonException) { }
                    }
                    Send(new { kind = "state", url = url.GetLeftPart(UriPartial.Authority), engine = ready, enabled = network.Enabled,
                        endpoint = network.Gateway?.Endpoint, selected = network.Profile?.Address, detail = network.Detail,
                        networks = PrivateNetwork.Addresses().Select(n => new { ip = n.Address.ToString(), label = n.Label }),
                        devices = identity.Devices.Select(n => new { id = n.Id, name = n.Name }) });
                }

                await Status();
                while (await Console.In.ReadLineAsync() is string line)
                {
                    try
                    {
                        using var json = JsonDocument.Parse(line);
                        var request = json.RootElement;
                        string Field(string key) => request.GetProperty(key).GetString()!;
                        switch (Field("op"))
                        {
                            case "status": break;
                            case "connect":
                                var target = ExternalComfy.Validate(Field("url"));
                                if (!network.Enabled)
                                {
                                    var address = Field("address");
                                    await comfy.ConnectAsync(target.AbsoluteUri, default);
                                    if (target.Port != url.Port)
                                    {
                                        await network.DisposeAsync(); url = target; network = NewConnection();
                                    }
                                    Data.Save(settingsFile, new Settings(url.AbsoluteUri));
                                    await network.EnableAsync(address);
                                }
                                break;
                            case "disconnect": await network.DisableAsync(); break;
                            case "invite":
                                if (network.Gateway?.Endpoint is not string endpoint) throw new IOException("Ative a conexão primeiro.");
                                var invite = identity.CreateInvite(endpoint);
                                Send(new { kind = "invite", uri = invite.Uri, expires = invite.Expires.ToUnixTimeSeconds() });
                                break;
                            case "cancel-invite": identity.CancelInvite(); break;
                            case "answer":
                                if (approvals.TryGetValue(Field("id"), out var answer)) answer.TrySetResult(request.GetProperty("accept").GetBoolean());
                                break;
                            case "revoke": identity.Revoke(Field("id")); break;
                            case "quit": return 0;
                            default: throw new IOException("Comando desconhecido.");
                        }
                    }
                    catch (Exception ex) { Send(new { kind = "error", message = ex.Message }); }
                    await Status();
                }
            }
            finally { await network.DisposeAsync(); }
            return 0;
        }
        catch (Exception ex) { Send(new { kind = "fatal", message = ex.Message }); return 1; }
    }
}
