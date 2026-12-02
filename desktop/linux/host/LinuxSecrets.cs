using System.Diagnostics;
using System.Security.Cryptography;
using System.Text;

namespace Bwdacc.Desktop;

internal static class LinuxSecrets
{
    private static byte[]? master;
    private static readonly byte[] Context = "bwdacc-linux-identity/v1"u8.ToArray();

    internal static void Open(string identityDir)
    {
        string? encoded = Keyring("lookup", null);
        if (encoded == null)
        {
            if (File.Exists(Path.Combine(identityDir, PairingIdentity.KeyFile)) || File.Exists(Path.Combine(identityDir, PairingIdentity.DevicesFile)))
                throw new IOException("Desbloqueie o chaveiro usado no pareamento e abra o conector novamente.");
            encoded = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32));
            Keyring("store", encoded);
            if (Keyring("lookup", null) != encoded) throw new IOException("NÃ£o foi possÃ­vel verificar o chaveiro do desktop.");
        }
        master = Convert.FromBase64String(encoded);
        if (master.Length != 32) throw new IOException("Chave do conector invÃ¡lida.");
    }

    private static string? Keyring(string action, string? input)
    {
        var info = new ProcessStartInfo("/usr/bin/secret-tool") { UseShellExecute = false, RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true };
        info.ArgumentList.Add(action);
        if (input != null) info.ArgumentList.Add("--label=bwdacc Desktop");
        foreach (var arg in new[] { "application", "bwdacc-desktop", "purpose", "pairing-v1" }) info.ArgumentList.Add(arg);
        using var process = Process.Start(info)!;
        if (input != null) process.StandardInput.Write(input);
        process.StandardInput.Close();
        if (!process.WaitForExit(60000)) { process.Kill(); throw new IOException("Tempo esgotado ao abrir o chaveiro do desktop."); }
        if (process.ExitCode != 0)
        {
            if (action == "lookup" && process.ExitCode == 1 && string.IsNullOrWhiteSpace(process.StandardError.ReadToEnd())) return null;
            throw new IOException("Desbloqueie o chaveiro da sessÃ£o Linux e abra o bwdacc novamente.");
        }
        return process.StandardOutput.ReadToEnd().TrimEnd('\r', '\n');
    }

    internal static byte[] Protect(byte[] plain)
    {
        var result = new byte[28 + plain.Length];
        RandomNumberGenerator.Fill(result.AsSpan(0, 12));
        using var aes = new AesGcm(master!, 16);
        aes.Encrypt(result.AsSpan(0,12), plain, result.AsSpan(28), result.AsSpan(12,16), Context);
        return result;
    }

    internal static byte[] Unprotect(byte[] encrypted)
    {
        if (encrypted.Length < 28) throw new IOException("Arquivo de identidade invÃ¡lido.");
        var plain = new byte[encrypted.Length - 28];
        using var aes = new AesGcm(master!, 16);
        aes.Decrypt(encrypted.AsSpan(0,12), encrypted.AsSpan(28), encrypted.AsSpan(12,16), plain, Context);
        return plain;
    }
}
