using System;
using System.IO;
using UnityEngine;

public static class LiveContent
{
    public static LiveContentManifest Current;
    public static LiveContentStore Store;

    public static int X(string id) { return Current == null ? 0 : Current.Offset(id, true); }
    public static int Y(string id) { return Current == null ? 0 : Current.Offset(id, false); }

    // Data/image caches are versioned independently of credentials, hotkeys and player settings.
    public static string CacheKey(string key)
    {
        string name = key.StartsWith("MAIN_", StringComparison.Ordinal) ? key.Substring(5) : key;
        // The legacy bulk UI bundle is a fallback, not a complete new release. Keep it available:
        // patches override only their own named PNGs before mImage consults this old RMS bundle.
        bool image = name.StartsWith("SUB_image", StringComparison.Ordinal)
            || name.StartsWith("dataeff_SKILL", StringComparison.Ordinal) || name == "VerdataImageSave";
        bool data = name.StartsWith("Verdata", StringComparison.Ordinal) || name == "dataMon" || name == "dataPotion" || name == "dataAttri"
            || name == "dataNameMap" || name == "dataNamePotionquest" || name == "dataUpgradeSave" || name == "dataPotionClan" || name == "dataCharPart";
        if (Current == null)
            return key.StartsWith("SUB_image", StringComparison.Ordinal) ? "LC_legacy_" + GlobalService.VerImageSave + "_" + key : key;
        if (!image && !data) return key;
        string revision = image ? Current.imageRevision : Current.dataRevision;
        if (key.StartsWith("SUB_image", StringComparison.Ordinal)) revision += "_" + GlobalService.VerImageSave;
        return "LC_" + revision + "_" + key;
    }

    public static mImage Ui(string logicalPath) { return Image("ui", logicalPath, 0); }
    public static mImage Icon(int id) { return Image("icon", null, id); }

    private static mImage Image(string kind, string logicalPath, int id)
    {
        if (Current == null || Store == null) return null;
        foreach (LiveContentFile file in Current.files)
        {
            if (file.zoom != mGraphics.zoomLevel || file.kind != kind || (kind == "ui" ? file.path != logicalPath : file.icon != id)) continue;
            try
            {
                byte[] bytes = Store.Read(file);
                return mImage.createImage(ArrayCast.cast(bytes), 0, bytes.Length);
            }
            catch (Exception ex) { Debug.LogWarning("Live content image unavailable: " + ex.GetType().Name); return null; }
        }
        return null;
    }

    public static void Move(int[][] positions, string id)
    {
        int dx = X(id), dy = Y(id);
        foreach (int[] position in positions) { position[0] += dx; position[1] += dy; }
    }
}

public static class LiveContentUpdater
{
    public const int Command = -110;
    public static volatile bool Active;
    private static volatile bool connectionFailed;
    public static string Status = "Đang kiểm tra cập nhật…";
    public static float Progress;
    private static GameCanvas canvas;
    private static LiveContentManifest candidate;
    private static string candidateJson;
    private static int index;
    private static byte[] incoming;
    private static int offset;
    private static long total;
    private static long received;
    private static float deadline;
    private static float finishAt;
    private static bool finishing;

    public static void Begin(GameCanvas owner)
    {
        canvas = owner;
        Active = true;
        connectionFailed = false;
        finishing = false;
        candidate = null;
        incoming = null;
        Progress = 0;
        try
        {
            LiveContent.Store = new LiveContentStore(Path.Combine(Application.persistentDataPath, "live-content"));
            LiveContent.Current = LiveContent.Store.Load(Parse, mGraphics.zoomLevel);
        }
        catch (Exception ex)
        {
            Debug.LogWarning("Live content cache unavailable: " + ex.GetType().Name);
            LiveContent.Store = null;
            LiveContent.Current = null;
        }
        GameCanvas.currentScreen = new LiveContentUpdateScreen();
        deadline = Time.realtimeSinceStartup + 6f;
        Status = "Đang kiểm tra cập nhật…";
        try
        {
            GameCanvas.connectDownload();
            Message request = new Message(Command);
            request.writer().writeByte(0);
            request.writer().writeByte(1);
            request.writer().writeByte(mGraphics.zoomLevel);
            Session_ME.gI().sendMessage(request);
        }
        catch (Exception) { connectionFailed = true; }
    }

    private static LiveContentManifest Parse(string json)
    {
        LiveContentManifest parsed = JsonUtility.FromJson<LiveContentManifest>(json);
        if (parsed == null) throw new InvalidDataException("Empty content manifest.");
        parsed.Validate();
        return parsed;
    }

    public static void ConnectionFailed() { connectionFailed = true; }

    public static void Tick()
    {
        if (!Active) return;
        if (finishing)
        {
            if (Time.realtimeSinceStartup < finishAt) return;
            // Finish outside Session_ME.update(): close() clears that method's receive queue.
            Session_ME.gI().close();
            GameCanvas.isLoadImage = false;
            Active = false;
            canvas.beginInitialImages();
            return;
        }
        if (connectionFailed || Time.realtimeSinceStartup > deadline) Fail("Không lấy được cập nhật; đang dùng bản đã có.");
    }

    public static void Receive(Message message)
    {
        if (!Active || finishing) return;
        try
        {
            int type = message.reader().readUnsignedByte();
            if (type == 0)
            {
                if (candidate != null) throw new InvalidDataException("Duplicate content manifest.");
                candidateJson = message.reader().readUTF();
                if (System.Text.Encoding.UTF8.GetByteCount(candidateJson) > LiveContentStore.MaxManifestBytes)
                    throw new InvalidDataException("Manifest too large.");
                candidate = Parse(candidateJson);
                if (LiveContent.Store == null) throw new IOException("Content cache unavailable.");
                index = 0;
                total = received = 0;
                foreach (LiveContentFile file in candidate.files)
                    if (file.zoom == mGraphics.zoomLevel && !LiveContent.Store.HasValidFile(file)) total += file.size;
                Status = "Đang cập nhật " + candidate.version + "…";
                NextFile();
            }
            else if (type == 1)
            {
                string release = message.reader().readUTF();
                int fileIndex = message.reader().readUnsignedShort();
                int start = message.reader().readInt();
                int size = message.reader().readUnsignedShort();
                if (candidate == null || incoming == null || release != candidate.release || fileIndex != index || start != offset
                    || size <= 0 || size > 24 * 1024 || offset + size > incoming.Length)
                    throw new InvalidDataException("Unexpected asset chunk.");
                for (int i = 0; i < size; i++) incoming[offset + i] = message.reader().readUnsignedByte();
                offset += size;
                received += size;
                Progress = total == 0 ? 1f : (float)received / total;
                deadline = Time.realtimeSinceStartup + 15f;
                if (offset == incoming.Length)
                {
                    Texture2D probe = new Texture2D(2, 2);
                    try { if (!probe.LoadImage(incoming)) throw new InvalidDataException("Image cannot be decoded."); }
                    finally { UnityEngine.Object.Destroy(probe); }
                    LiveContent.Store.Put(candidate.files[index], incoming);
                    incoming = null;
                    index++;
                    NextFile();
                }
                else RequestChunk();
            }
            else Fail("Máy chủ chưa có gói cập nhật; đang dùng bản đã có.");
        }
        catch (Exception ex)
        {
            Debug.LogWarning("Live content update rejected: " + ex.GetType().Name);
            Fail("Cập nhật chưa hoàn tất; giữ nguyên bản đã có.");
        }
    }

    private static void NextFile()
    {
        while (index < candidate.files.Length)
        {
            LiveContentFile file = candidate.files[index];
            if (file.zoom == mGraphics.zoomLevel && !LiveContent.Store.HasValidFile(file))
            {
                incoming = new byte[file.size];
                offset = 0;
                RequestChunk();
                return;
            }
            index++;
        }
        bool changed = LiveContent.Current == null || LiveContent.Current.release != candidate.release;
        if (changed) LiveContent.Store.Commit(candidate, candidateJson, mGraphics.zoomLevel);
        LiveContent.Current = candidate;
        Progress = 1f;
        Status = changed ? "Đã cập nhật " + candidate.version : "Đang dùng phiên bản mới nhất: " + candidate.version;
        if (changed && !string.IsNullOrEmpty(candidate.message)) Status += "\n" + candidate.message;
        Debug.Log("Live content ready: " + candidate.release + ", version " + candidate.version + ", downloaded " + received + " bytes");
        finishing = true;
        finishAt = Time.realtimeSinceStartup + (changed ? 1.6f : 0.5f);
    }

    private static void RequestChunk()
    {
        Message request = new Message(Command);
        request.writer().writeByte(1);
        request.writer().writeUTF(candidate.release);
        request.writer().writeShort(index);
        request.writer().writeByte(mGraphics.zoomLevel);
        request.writer().writeInt(offset);
        Session_ME.gI().sendMessage(request);
        deadline = Time.realtimeSinceStartup + 15f;
    }

    private static void Fail(string reason)
    {
        Status = reason;
        incoming = null;
        finishing = true;
        finishAt = Time.realtimeSinceStartup + 1.2f;
    }
}

public class LiveContentUpdateScreen : MainScreen
{
    public override void update() { LiveContentUpdater.Tick(); }

    public override void paint(mGraphics g)
    {
        g.setColor(0x142034);
        g.fillRect(0, 0, MotherCanvas.w, MotherCanvas.h);
        int centerX = MotherCanvas.hw, centerY = MotherCanvas.hh;
        mFont.tahoma_7b_white.drawString(g, "HẢI TẶC MEOW", centerX, centerY - 52, 2);
        string[] lines = LiveContentUpdater.Status.Split('\n');
        for (int i = 0; i < lines.Length; i++)
        {
            string[] wrapped = mFont.tahoma_7_white.splitFontArray(lines[i], MotherCanvas.w - 24);
            for (int j = 0; j < wrapped.Length; j++)
                mFont.tahoma_7_white.drawString(g, wrapped[j], centerX, centerY - 25 + (i * 2 + j) * 14, 2);
        }
        g.setColor(0x34465B);
        g.fillRect(centerX - 90, centerY + 36, 180, 8);
        g.setColor(0xE8C373);
        g.fillRect(centerX - 90, centerY + 36, (int)(180 * LiveContentUpdater.Progress), 8);
    }
}
