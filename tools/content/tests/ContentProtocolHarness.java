import core.LiveContentRepository;
import core.LiveContentService;
import io.Message;
import io.Session;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;

/** Loopback-only test process: actual production service/packet writer, no database or game server startup. */
public class ContentProtocolHarness {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("repository")) {
            LiveContentRepository repo = new LiveContentRepository(Path.of("data/live-content"));
            if (!repo.current().contains("\"schema\":1")) throw new AssertionError("Manifest not loaded");
            try { repo.manifest("../htth.conf"); throw new AssertionError("Traversal accepted"); }
            catch (java.io.IOException expected) { }
            System.out.println("Java repository validation passed");
            return;
        }
        try (ServerSocket server = new ServerSocket(0, 8, java.net.InetAddress.getLoopbackAddress())) {
            System.out.println("PORT=" + server.getLocalPort());
            System.out.flush();
            while (true) {
                try (Socket socket = server.accept()) {
                    DataInputStream input = new DataInputStream(socket.getInputStream());
                    DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                    while (true) {
                        byte command = input.readByte();
                        int size = input.readUnsignedShort();
                        Message request = new Message(command, input.readNBytes(size));
                        Session session = new Session();
                        LiveContentService.handle(session, request);
                        byte[] bytes = session.response.getData();
                        output.writeByte(session.response.cmd);
                        output.writeShort(bytes.length);
                        output.write(bytes);
                        output.flush();
                    }
                } catch (java.io.EOFException expected) { }
            }
        }
    }
}
