using System;
using System.Collections.Generic;
using System.IO;
using System.Net.Sockets;
using System.Text;
using System.Web.Script.Serialization;

// Unity APIs are replaced only at the boundary. The updater, validator and transactional cache are production files.
namespace UnityEngine {
    public static class Application { public static string persistentDataPath; }
    public static class Time { public static float realtimeSinceStartup; }
    public static class Debug { public static void Log(object value) { Console.WriteLine(value); } public static void LogWarning(object value) { Console.WriteLine(value); } }
    public static class JsonUtility { public static T FromJson<T>(string json) { return new JavaScriptSerializer().Deserialize<T>(json); } }
    public class Object { public static void Destroy(object value) { } }
    public class Texture2D { public Texture2D(int width, int height) { } public bool LoadImage(byte[] bytes) { return LiveContentStore.IsPng(bytes); } }
}
public class MainScreen { public virtual void update() { } public virtual void paint(mGraphics g) { } }
public class GameCanvas {
    public static MainScreen currentScreen;
    public static bool isLoadImage;
    public bool began;
    public static void connectDownload() { Session_ME.gI().Connect(); }
    public void beginInitialImages() { began = true; }
}
public class GlobalService { public static short VerImageSave = 148; }
public class MotherCanvas { public static int w = 512, h = 275, hw = 256, hh = 137; }
public class mGraphics { public static int zoomLevel = 2; public void setColor(int color) { } public void fillRect(int x,int y,int w,int h) { } }
public class mFont {
    public static mFont tahoma_7_white = new mFont(), tahoma_7b_white = new mFont();
    public void drawString(mGraphics g,string text,int x,int y,int align) { }
    public string[] splitFontArray(string text,int width) { return new[] {text}; }
}
public class mImage {
    public static mImage createImage(sbyte[] bytes,int offset,int size) { return new mImage(); }
}
public class ArrayCast {
    public static sbyte[] cast(byte[] source) { sbyte[] target = new sbyte[source.Length]; Buffer.BlockCopy(source,0,target,0,source.Length); return target; }
}
public class Message {
    public sbyte command;
    private PacketWriter output;
    private PacketReader input;
    public Message(int command) { this.command = (sbyte)command; output = new PacketWriter(); }
    public Message(sbyte command,byte[] data) { this.command=command; input=new PacketReader(data); }
    public PacketWriter writer() { return output; }
    public PacketReader reader() { return input; }
    public byte[] getData() { return output.stream.ToArray(); }
}
public class PacketWriter {
    public MemoryStream stream = new MemoryStream();
    public void writeByte(int value) { stream.WriteByte((byte)value); }
    public void writeShort(int value) { writeByte(value >> 8); writeByte(value); }
    public void writeInt(int value) { writeByte(value >> 24); writeByte(value >> 16); writeByte(value >> 8); writeByte(value); }
    public void writeUTF(string value) { byte[] bytes=Encoding.UTF8.GetBytes(value); writeShort(bytes.Length); stream.Write(bytes,0,bytes.Length); }
}
public class PacketReader {
    private MemoryStream stream;
    public PacketReader(byte[] bytes) { stream=new MemoryStream(bytes); }
    public byte readUnsignedByte() { int next=stream.ReadByte(); if(next<0)throw new EndOfStreamException(); return (byte)next; }
    public ushort readUnsignedShort() { return (ushort)((readUnsignedByte()<<8)|readUnsignedByte()); }
    public int readInt() { return (readUnsignedByte()<<24)|(readUnsignedByte()<<16)|(readUnsignedByte()<<8)|readUnsignedByte(); }
    public string readUTF() { int length=readUnsignedShort(); byte[] bytes=new byte[length]; for(int i=0;i<length;i++)bytes[i]=readUnsignedByte(); return Encoding.UTF8.GetString(bytes); }
}
public class Session_ME {
    private static Session_ME instance=new Session_ME();
    public static int Port;
    private TcpClient socket;
    private Queue<Message> queue=new Queue<Message>();
    public static Session_ME gI() { return instance; }
    public void Connect() { socket=new TcpClient("127.0.0.1",Port); socket.ReceiveTimeout=3000; }
    public void sendMessage(Message message) { queue.Enqueue(message); }
    public void close() { if(socket!=null)socket.Close(); queue.Clear(); }
    public bool Pump() {
        if(queue.Count==0)return false;
        Message request=queue.Dequeue();
        byte[] bytes=request.getData(); NetworkStream wire=socket.GetStream();
        wire.WriteByte((byte)request.command); wire.WriteByte((byte)(bytes.Length>>8)); wire.WriteByte((byte)bytes.Length); wire.Write(bytes,0,bytes.Length);
        int command=wire.ReadByte(), high=wire.ReadByte(), low=wire.ReadByte(); if(low<0)throw new EndOfStreamException();
        byte[] response=new byte[(high<<8)|low]; int received=0;
        while(received<response.Length) { int count=wire.Read(response,received,response.Length-received); if(count==0)throw new EndOfStreamException(); received+=count; }
        LiveContentUpdater.Receive(new Message((sbyte)command,response));
        return true;
    }
}

public static class ClientHarness {
    private static int checks;
    private static void Check(bool value,string label) { if(!value)throw new Exception(label); checks++; }
    private static GameCanvas Open() {
        GameCanvas canvas=new GameCanvas();
        LiveContentUpdater.Begin(canvas);
        int packets=0;
        while(Session_ME.gI().Pump()) { if(++packets>2000)throw new Exception("Unbounded download"); }
        UnityEngine.Time.realtimeSinceStartup+=2;
        LiveContentUpdater.Tick();
        Check(canvas.began,"Startup did not continue");
        return canvas;
    }
    public static void Main(string[] args) {
        Session_ME.Port=int.Parse(args[0]);
        UnityEngine.Application.persistentDataPath=args[1];
        string publishedRoot=args[2];
        Open();
        Check(LiveContent.Current!=null && LiveContent.Current.version=="test-a","First install failed");
        Check(LiveContentUpdater.Progress==1f,"Download did not complete");
        Check(LiveContent.Current.files.Length==2,"UI and item icon not both installed");
        string oldRelease=LiveContent.Current.release;
        string[] commits=Directory.GetFiles(Path.Combine(args[1],"live-content","commits"),"*.json");
        Check(commits.Length==1,"Expected one complete commit");
        Open();
        Check(Directory.GetFiles(Path.Combine(args[1],"live-content","commits"),"*.json").Length==1,"Unchanged release was recommitted");
        Check(LiveContent.CacheKey("MAIN_user_pass")=="MAIN_user_pass","Account key was modified");
        Check(LiveContent.CacheKey("MAIN_user_last")=="MAIN_user_last","Last account was modified");
        Check(LiveContent.CacheKey("SUB_TYPETOUCH")=="SUB_TYPETOUCH","Player settings were modified");
        Check(LiveContent.CacheKey("Main_Image__interface_info.png")=="Main_Image__interface_info.png","Legacy bulk UI fallback was hidden");
        Check(LiveContent.CacheKey("MAIN_dataPotion").StartsWith("LC_1_"),"Item data cache not versioned");
        Check(LiveContent.CacheKey("MAIN_VerdataPotion").StartsWith("LC_1_"),"Item version cache not versioned");
        Check(LiveContent.Ui("/interface/test.png")!=null && LiveContent.Icon(2456)!=null,"Patched asset lookup failed");
        // A new release fails mid-download: previous active content and account keys remain usable.
        File.Copy(Path.Combine(publishedRoot,"next.txt"),Path.Combine(publishedRoot,"current.txt"),true);
        string badObject=File.ReadAllText(Path.Combine(publishedRoot,"corrupt-object.txt")).Trim();
        byte[] original=File.ReadAllBytes(badObject); byte[] corrupt=(byte[])original.Clone(); corrupt[corrupt.Length-1]^=1; File.WriteAllBytes(badObject,corrupt);
        Open();
        Check(LiveContent.Current.release==oldRelease,"Incomplete update replaced active content");
        Check(Directory.GetFiles(Path.Combine(args[1],"live-content","commits"),"*.json").Length==1,"Incomplete update created a commit");
        File.WriteAllBytes(badObject,original);
        Open();
        Check(LiveContent.Current.version=="test-b","Repaired second update not installed");
        Check(LiveContent.X("skills")==-12 && LiveContent.Y("skills")==-8,"Remote HUD configuration not applied");
        int[][] hitboxes={new[]{50,80},new[]{85,80}}; LiveContent.Move(hitboxes,"skills");
        Check(hitboxes[0][0]==38 && hitboxes[0][1]==72 && hitboxes[1][0]==73,"Skill hitboxes did not move with render positions");
        Check(LiveContent.CacheKey("MAIN_dataPotion").StartsWith("LC_2_"),"New item data revision reused stale cache");
        Check(LiveContent.CacheKey("SUB_image2456").StartsWith("LC_2_148_"),"New item image reused stale cache");
        // Corrupt the newest local object: startup chooses the older COMPLETE release.
        LiveContentFile newest=LiveContent.Current.files[0];
        File.WriteAllBytes(Path.Combine(args[1],"live-content","objects",newest.sha256+".png"),new byte[]{1,2,3});
        LiveContentManifest restored=LiveContent.Store.Load(json=>new JavaScriptSerializer().Deserialize<LiveContentManifest>(json),2);
        Check(restored!=null && restored.release==oldRelease,"Corrupt local release did not roll back");
        // An old/offline server must not trap the player on the update screen.
        GameCanvas fallback=new GameCanvas(); LiveContentUpdater.Begin(fallback);
        UnityEngine.Time.realtimeSinceStartup+=7; LiveContentUpdater.Tick();
        UnityEngine.Time.realtimeSinceStartup+=2; LiveContentUpdater.Tick();
        Check(fallback.began && LiveContent.Current.release==oldRelease,"Timeout fallback failed");
        LiveContentManifest invalid=new JavaScriptSerializer().Deserialize<LiveContentManifest>(File.ReadAllText(commits[0]));
        invalid.files[0].path="/../htth.conf.png";
        bool rejected=false; try { invalid.Validate(); } catch(InvalidDataException) { rejected=true; }
        Check(rejected,"Traversal path accepted by client");
        Console.WriteLine("Client updater integration passed: "+checks+" checks.");
    }
}
