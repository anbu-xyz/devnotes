package uk.anbu.devnotes.util;

import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Node;

import java.util.ArrayList;
import java.util.List;

/** Finds the fenced blocks of a parsed page. */
public final class FencedBlocks {

    private FencedBlocks() {
    }

    /** Every fenced block below the node, including those in lists and quotes, in page order. */
    public static List<FencedCodeBlock> in(Node parent) {
        var found = new ArrayList<FencedCodeBlock>();
        for (var node = parent.getFirstChild(); node != null; node = node.getNext()) {
            if (node instanceof FencedCodeBlock fence) {
                found.add(fence);
            }
            found.addAll(in(node));
        }
        return found;
    }
}
