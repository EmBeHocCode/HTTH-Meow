package core;

import io.Message;
import io.Session;
import java.io.IOException;
import java.nio.file.Path;

/** Optional pre-login protocol. Older clients never request it; older servers simply ignore opcode -110. */
public final class LiveContentService {
    public static final int COMMAND = -110;
    private static final LiveContentRepository REPOSITORY = new LiveContentRepository(Path.of("data/live-content"));

    public static void handle(Session session, Message request) throws IOException {
        Message response = new Message(COMMAND);
        try {
            int type = request.reader().readUnsignedByte();
            if (type == 0) {
                if (request.reader().readUnsignedByte() != 1) throw new IOException("Unsupported content protocol");
                int zoom = request.reader().readUnsignedByte();
                if (zoom < 1 || zoom > 4) throw new IOException("Invalid zoom");
                response.writer().writeByte(0);
                response.writer().writeUTF(REPOSITORY.current());
            } else if (type == 1) {
                String release = request.reader().readUTF();
                int index = request.reader().readUnsignedShort();
                int zoom = request.reader().readUnsignedByte();
                int offset = request.reader().readInt();
                byte[] bytes = REPOSITORY.chunk(release, index, zoom, offset);
                response.writer().writeByte(1);
                response.writer().writeUTF(release);
                response.writer().writeShort(index);
                response.writer().writeInt(offset);
                response.writer().writeShort(bytes.length);
                response.writer().write(bytes);
            } else throw new IOException("Unknown content request");
            session.addmsg(response);
        } catch (IOException | RuntimeException e) {
            Message error = new Message(COMMAND);
            error.writer().writeByte(2);
            error.writer().writeUTF("Khong tai duoc goi cap nhat. Hay thu lai sau.");
            session.addmsg(error);
        }
    }
}
