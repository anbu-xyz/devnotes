package uk.anbu.devnotes.mdtransform;

import org.commonmark.node.FencedCodeBlock;

import java.util.Optional;

/** Writes one kind of fenced code block as plain Markdown. */
public interface MarkdownHandler {

    /** The fence's info string. */
    String type();

    default boolean handles(String info) {
        return type().equals(info);
    }

    /** What replaces the block, or empty to leave its source as written. */
    Optional<String> markdown(FencedCodeBlock block);
}
