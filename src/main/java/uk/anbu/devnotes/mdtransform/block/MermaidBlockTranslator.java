package uk.anbu.devnotes.mdtransform.block;

import org.commonmark.node.FencedCodeBlock;
import uk.anbu.devnotes.mdtransform.BlockHandler;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.Node;

import java.util.Optional;

import static j2html.TagCreator.div;

public class MermaidBlockTranslator implements BlockHandler {

    @Override
    public String type() {
        return "mermaid";
    }

    @Override
    public Optional<Node> html(FencedCodeBlock block) {
        var mermaidBlockNode = new HtmlBlock();
        mermaidBlockNode.setLiteral(div().withClass("mermaid").withText(block.getLiteral()).render());
        return Optional.of(mermaidBlockNode);
    }
}
