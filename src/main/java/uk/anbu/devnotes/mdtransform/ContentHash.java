package uk.anbu.devnotes.mdtransform;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Short ids made from a block's text. */
public final class ContentHash {

    private ContentHash() {
    }

    public static String of(String input) {
        try {
            var hash = MessageDigest.getInstance("SHA-256").digest(input.getBytes(Charset.defaultCharset()));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
