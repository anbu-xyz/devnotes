package uk.anbu.devnotes.mdtransform;

import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Node;

import java.util.Optional;

/** Turns one kind of fenced code block into what the page shows for it. */
public interface BlockHandler {

    /** The fence's info string. Its source is kept on the page as {@code hidden-<type>}. */
    String type();

    default boolean handles(String info) {
        return type().equals(info);
    }

    /** The node to show for the block, or empty when nothing could be made of it. */
    Optional<Node> html(FencedCodeBlock block);

    /** Whether the node goes after the block's source instead of before it. */
    default boolean afterSource() {
        return false;
    }

    /** Names what failed in an error message. */
    default String errorSubject() {
        return type() + " block";
    }
}
