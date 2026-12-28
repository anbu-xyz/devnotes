package uk.anbu.devnotes.mdtransform;

import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Node;
import org.commonmark.node.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * Applies the handlers to a page's fenced code blocks, in page order. Each block's source stays in the
 * document, renamed to {@code hidden-<type>}, so that the page can still edit and refresh it.
 */
@Slf4j
public class BlockTransform {

    private final List<BlockHandler> handlers;

    public BlockTransform(List<BlockHandler> handlers) {
        this.handlers = List.copyOf(handlers);
    }

    public void apply(Node document) {
        // collected first, as handling a block adds nodes next to it
        var blocks = new ArrayList<FencedCodeBlock>();
        document.accept(new AbstractVisitor() {
            @Override
            public void visit(FencedCodeBlock block) {
                blocks.add(block);
            }
        });
        blocks.forEach(this::apply);
    }

    private void apply(FencedCodeBlock block) {
        var handler = handlers.stream().filter(h -> h.handles(block.getInfo())).findFirst().orElse(null);
        if (handler == null) {
            return;
        }
        try {
            var node = handler.html(block);
            if (node.isEmpty()) {
                block.insertBefore(new Text("Error: Unable to render " + handler.errorSubject()));
                return;
            }
            if (handler.afterSource()) {
                block.insertAfter(node.get());
            } else {
                block.insertBefore(node.get());
            }
            block.setInfo("hidden-" + handler.type());
        } catch (Exception e) {
            log.error("Error rendering {}", handler.errorSubject(), e);
            block.insertBefore(new Text("Error rendering " + handler.errorSubject() + ": " + e.getMessage()));
        }
    }
}
