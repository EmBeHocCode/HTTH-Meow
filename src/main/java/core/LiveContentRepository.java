package core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.JSONValue;

/** Immutable, public game assets only. No account/SQL/config files are reachable through this repository. */
public final class LiveContentRepository {
    public static final int CHUNK_SIZE = 24 * 1024;
    // Legacy Unity readUTF uses a signed short; packets must stay below 32768 encoded bytes.
    public static final int MAX_MANIFEST = 28 * 1024;
    private final Path root;

    public LiveContentRepository(Path directory) { root = directory.toAbsolutePath().normalize(); }

    public String current() throws IOException {
        String release = Files.readString(root.resolve("current.txt"), StandardCharsets.US_ASCII).trim();
        return manifest(release);
    }

    public String manifest(String release) throws IOException {
        requireHash(release);
        Path file = root.resolve("releases").resolve(release + ".json");
        if (Files.size(file) > MAX_MANIFEST) throw new IOException("Manifest too large");
        String json = Files.readString(file, StandardCharsets.UTF_8);
        JSONObject parsed = parse(json);
        if (!release.equals(parsed.get("release"))) throw new IOException("Release mismatch");
        return json;
    }

    public byte[] chunk(String release, int index, int zoom, int offset) throws IOException {
        JSONObject parsed = parse(manifest(release));
        JSONArray files = (JSONArray) parsed.get("files");
        if (index < 0 || index >= files.size()) throw new IOException("Unknown asset");
        JSONObject asset = (JSONObject) files.get(index);
        if (number(asset, "zoom") != zoom) throw new IOException("Wrong asset zoom");
        String hash = (String) asset.get("sha256");
        requireHash(hash);
        int size = number(asset, "size");
        if (size <= 0 || size > 4 * 1024 * 1024 || offset < 0 || offset >= size || offset % CHUNK_SIZE != 0)
            throw new IOException("Invalid asset range");
        Path object = root.resolve("objects").resolve(hash + ".png");
        if (!Files.isRegularFile(object, LinkOption.NOFOLLOW_LINKS) || Files.size(object) != size)
            throw new IOException("Asset missing");
        // Hash the complete bounded object before serving any bytes; publication is content addressed.
        byte[] bytes = Files.readAllBytes(object);
        try {
            if (!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(hash))
                throw new IOException("Asset checksum failed");
        } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
        return java.util.Arrays.copyOfRange(bytes, offset, Math.min(offset + CHUNK_SIZE, size));
    }

    private static void requireHash(String hash) throws IOException {
        if (hash == null || !hash.matches("[a-f0-9]{64}")) throw new IOException("Invalid release/object ID");
    }

    private static int number(JSONObject object, String name) throws IOException {
        Object value = object.get(name);
        if (!(value instanceof Number)) throw new IOException("Invalid numeric field");
        return ((Number) value).intValue();
    }

    private static JSONObject parse(String json) throws IOException {
        Object raw = JSONValue.parse(json);
        if (!(raw instanceof JSONObject)) throw new IOException("Invalid manifest");
        JSONObject data = (JSONObject) raw;
        if (number(data, "schema") != 1 || !(data.get("files") instanceof JSONArray)
            || ((JSONArray) data.get("files")).size() > 256) throw new IOException("Unsupported manifest");
        return data;
    }
}
