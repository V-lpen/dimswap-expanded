package me.badpa.dimswap.editor;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Splits editor messages into {@link EditorPacket} chunks and puts them back together. */
public final class EditorWire {
    /** Bytes of message per chunk; keeps every packet well under the 32 KiB client→server limit. */
    public static final int CHUNK = 30_000;
    /** Largest message either side accepts. */
    public static final int MAX_MESSAGE = 1 << 20;
    /** Bumped when the message format changes; client and server must match. */
    public static final int PROTOCOL = 1;

    private EditorWire() {}

    public static List<EditorPacket> split(long session, boolean toClient, String message) {
        byte[] all = message.getBytes(StandardCharsets.UTF_8);
        if (all.length > MAX_MESSAGE) throw new IllegalArgumentException("message too large (" + all.length + " bytes)");
        int parts = Math.max(1, (all.length + CHUNK - 1) / CHUNK);
        List<EditorPacket> out = new ArrayList<>(parts);
        for (int i = 0; i < parts; i++) {
            out.add(new EditorPacket(toClient, session, i, parts,
                    Arrays.copyOfRange(all, i * CHUNK, Math.min(all.length, (i + 1) * CHUNK))));
        }
        return out;
    }

    /** Collects the chunks of one message at a time, in order. Not thread-safe. */
    public static final class Assembler {
        private ByteArrayOutputStream buf;
        private long session;
        private int next, parts;

        /**
         * Add a chunk. Returns the whole message once its last chunk arrived, else null.
         * Throws IllegalArgumentException (and forgets the partial message) on a chunk out of
         * order, a chunk from another session, or a message over {@link #MAX_MESSAGE}.
         */
        public String accept(EditorPacket p) {
            int maxParts = (MAX_MESSAGE + CHUNK - 1) / CHUNK;
            if (p.parts() < 1 || p.parts() > maxParts || p.part() < 0 || p.part() >= p.parts()) {
                reset();
                throw new IllegalArgumentException("bad chunk " + p.part() + "/" + p.parts());
            }
            if (p.part() == 0) {
                buf = new ByteArrayOutputStream();
                session = p.session();
                next = 0;
                parts = p.parts();
            }
            if (buf == null || p.part() != next || p.parts() != parts || p.session() != session) {
                reset();
                throw new IllegalArgumentException("chunk out of order");
            }
            if (buf.size() + p.data().length > MAX_MESSAGE) {
                reset();
                throw new IllegalArgumentException("message too large");
            }
            buf.writeBytes(p.data());
            next++;
            if (next < parts) return null;
            String msg = buf.toString(StandardCharsets.UTF_8);
            reset();
            return msg;
        }

        public void reset() {
            buf = null;
            next = 0;
            parts = 0;
        }
    }
}
