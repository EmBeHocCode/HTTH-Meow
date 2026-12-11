using System;
using System.Collections.Generic;
using System.IO;
using System.Security.Cryptography;
using System.Text;

[Serializable]
public class LiveContentManifest
{
    public int schema;
    public int minProtocol;
    public string release;
    public string version;
    public string message;
    public string dataRevision;
    public string imageRevision;
    public LiveHudOffset[] hud;
    public LiveContentFile[] files;

    public void Validate()
    {
        if (schema != 1 || minProtocol != 1 || !LiveContentStore.IsHash(release)
            || string.IsNullOrEmpty(version) || version.Length > 80
            || (message != null && message.Length > 240)
            || !IsRevision(dataRevision) || !IsRevision(imageRevision)
            || hud == null || hud.Length > 7 || files == null || files.Length > 256)
            throw new InvalidDataException("Unsupported content manifest.");
        HashSet<string> ids = new HashSet<string>();
        foreach (LiveHudOffset offset in hud)
        {
            if (offset == null || Array.IndexOf(new[] { "player", "target", "skills", "buffs", "effects", "move", "server" }, offset.id) < 0
                || !ids.Add(offset.id) || offset.dx < -256 || offset.dx > 256 || offset.dy < -256 || offset.dy > 256)
                throw new InvalidDataException("Invalid HUD offset.");
        }
        HashSet<string> keys = new HashSet<string>();
        long total = 0;
        foreach (LiveContentFile file in files)
        {
            if (file == null || file.zoom < 1 || file.zoom > 4 || file.size <= 0 || file.size > 4 * 1024 * 1024
                || !LiveContentStore.IsHash(file.sha256) || !ValidPath(file.path)
                || (file.kind != "ui" && file.kind != "icon")
                || (file.kind == "icon" && (file.icon < 0 || file.icon > 32767))
                || !keys.Add(file.zoom + ":" + file.kind + ":" + (file.kind == "ui" ? file.path : file.icon.ToString())))
                throw new InvalidDataException("Invalid content file.");
            total += file.size;
        }
        if (total > 32 * 1024 * 1024) throw new InvalidDataException("Content package is too large.");
    }

    private static bool IsRevision(string value)
    {
        if (string.IsNullOrEmpty(value) || value.Length > 48) return false;
        foreach (char c in value)
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_')) return false;
        return true;
    }

    private static bool ValidPath(string value)
    {
        if (string.IsNullOrEmpty(value) || value.Length > 160 || !value.StartsWith("/") || !value.EndsWith(".png", StringComparison.Ordinal)
            || value.Contains("..") || value.Contains("//")) return false;
        foreach (char c in value)
            if (!(char.IsLetterOrDigit(c) && c < 128) && c != '/' && c != '.' && c != '_' && c != '-') return false;
        return true;
    }

    public int Offset(string id, bool horizontal)
    {
        foreach (LiveHudOffset entry in hud) if (entry.id == id) return horizontal ? entry.dx : entry.dy;
        return 0;
    }
}

[Serializable]
public class LiveHudOffset { public string id; public int dx; public int dy; }

[Serializable]
public class LiveContentFile
{
    public string kind;
    public string path;
    public int icon;
    public int zoom;
    public int size;
    public string sha256;
}

// No Unity APIs here: the cache and its failure paths are also exercised by a standalone C# harness.
public class LiveContentStore
{
    public const int MaxManifestBytes = 48 * 1024;
    private readonly string root;

    public LiveContentStore(string rootPath)
    {
        root = Path.GetFullPath(rootPath);
        Directory.CreateDirectory(Path.Combine(root, "objects"));
        Directory.CreateDirectory(Path.Combine(root, "commits"));
    }

    public static bool IsHash(string value)
    {
        if (value == null || value.Length != 64) return false;
        foreach (char c in value) if (!((c >= 'a' && c <= 'f') || (c >= '0' && c <= '9'))) return false;
        return true;
    }

    public static string Hash(byte[] bytes)
    {
        using (SHA256 algorithm = SHA256.Create())
            return BitConverter.ToString(algorithm.ComputeHash(bytes)).Replace("-", "").ToLowerInvariant();
    }

    private string ObjectPath(LiveContentFile file)
    {
        if (!IsHash(file.sha256)) throw new InvalidDataException("Invalid object hash.");
        return Path.Combine(root, "objects", file.sha256 + ".png");
    }

    public bool HasValidFile(LiveContentFile file)
    {
        try
        {
            string filePath = ObjectPath(file);
            if (!File.Exists(filePath) || new FileInfo(filePath).Length != file.size) return false;
            byte[] bytes = File.ReadAllBytes(filePath);
            return Hash(bytes) == file.sha256 && IsPng(bytes);
        }
        catch (IOException) { return false; }
    }

    public static bool IsPng(byte[] bytes)
    {
        byte[] magic = { 137, 80, 78, 71, 13, 10, 26, 10 };
        if (bytes == null || bytes.Length < 33) return false;
        for (int i = 0; i < magic.Length; i++) if (bytes[i] != magic[i]) return false;
        if (bytes[12] != 73 || bytes[13] != 72 || bytes[14] != 68 || bytes[15] != 82) return false;
        long width = ((long)bytes[16] << 24) | ((long)bytes[17] << 16) | ((long)bytes[18] << 8) | bytes[19];
        long height = ((long)bytes[20] << 24) | ((long)bytes[21] << 16) | ((long)bytes[22] << 8) | bytes[23];
        return width > 0 && height > 0 && width <= 8192 && height <= 8192 && width * height <= 16 * 1024 * 1024;
    }

    public void Put(LiveContentFile file, byte[] bytes)
    {
        if (bytes.Length != file.size || Hash(bytes) != file.sha256 || !IsPng(bytes))
            throw new InvalidDataException("Content checksum or PNG header failed.");
        if (HasValidFile(file)) return;
        string destination = ObjectPath(file);
        string staging = destination + "." + Guid.NewGuid().ToString("N") + ".part";
        File.WriteAllBytes(staging, bytes);
        // Only a previously corrupt cache object can be replaced; an active manifest is never overwritten.
        if (File.Exists(destination)) File.Delete(destination);
        File.Move(staging, destination);
    }

    public byte[] Read(LiveContentFile file) { return File.ReadAllBytes(ObjectPath(file)); }

    public void Commit(LiveContentManifest manifest, string json, int zoom)
    {
        manifest.Validate();
        if (Encoding.UTF8.GetByteCount(json) > MaxManifestBytes) throw new InvalidDataException("Manifest is too large.");
        foreach (LiveContentFile file in manifest.files)
            if (file.zoom == zoom && !HasValidFile(file)) throw new InvalidDataException("Content package is incomplete.");
        string destination = Path.Combine(root, "commits", DateTime.UtcNow.Ticks.ToString("D19") + "-" + Guid.NewGuid().ToString("N") + ".json");
        File.WriteAllText(destination + ".part", json, new UTF8Encoding(false));
        File.Move(destination + ".part", destination);
    }

    public LiveContentManifest Load(Func<string, LiveContentManifest> parse, int zoom)
    {
        string[] commits = Directory.GetFiles(Path.Combine(root, "commits"), "*.json");
        Array.Sort(commits, StringComparer.Ordinal);
        for (int i = commits.Length - 1; i >= 0; i--)
        {
            try
            {
                if (new FileInfo(commits[i]).Length > MaxManifestBytes) continue;
                LiveContentManifest manifest = parse(File.ReadAllText(commits[i], Encoding.UTF8));
                manifest.Validate();
                bool valid = true;
                foreach (LiveContentFile file in manifest.files)
                    if (file.zoom == zoom && !HasValidFile(file)) { valid = false; break; }
                if (valid) return manifest;
            }
            catch (Exception) { /* Try the previous complete commit; never touch account/settings RMS. */ }
        }
        return null;
    }
}
