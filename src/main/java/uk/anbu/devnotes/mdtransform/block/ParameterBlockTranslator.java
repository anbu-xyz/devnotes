package uk.anbu.devnotes.mdtransform.block;

import org.commonmark.node.FencedCodeBlock;
import uk.anbu.devnotes.mdtransform.BlockHandler;
import java.util.Optional;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import j2html.tags.ContainerTag;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.Node;

import java.util.Map;

import static j2html.TagCreator.*;

@Slf4j
@RequiredArgsConstructor
public class ParameterBlockTranslator implements BlockHandler {
    private final ParameterRegistry parameterRegistry;

    @Override
    public String type() {
        return "parameter";
    }

    @Override
    public Optional<Node> html(FencedCodeBlock block) {
        return Optional.of(renderParameterBlock(block.getLiteral()));
    }

    @SneakyThrows
    public Node renderParameterBlock(String yaml) {
        ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
        Map<String, Object> params;
        try {
            params = yamlMapper.readValue(yaml, new TypeReference<>() {});
        } catch (Exception e) {
            ContainerTag<?> err = div().withText("Error parsing parameter block YAML: " + e.getMessage());
            var html = new HtmlBlock();
            html.setLiteral(err.render());
            return html;
        }

        if (params != null && !params.isEmpty()) {
            for (Map.Entry<String, Object> e : params.entrySet()) {
                String key = e.getKey();
                Object value = e.getValue();
                // a name with no value is left unset, so a data block's own default applies
                if (value != null && parameterRegistry.get(key) == null) {
                    parameterRegistry.put(key, value);
                }
            }
        }

        // Build a simple two-column table (key | value). No headers or footers.
        ContainerTag<?> tableTag = table();
        ContainerTag<?> tbodyTag = tbody();
        if (params != null && !params.isEmpty()) {
            for (Map.Entry<String, Object> e : params.entrySet()) {
                String key = e.getKey();
                Object value = e.getValue();
                String valueText = value == null ? "(null)" : value.toString();
                if (parameterRegistry.get(key) != value) {
                    value = parameterRegistry.get(key);
                    String overridesText = String.format(" (overrides default: %s)", valueText);
                    valueText = value == null ? "(null)" : value.toString();
                    valueText += overridesText;
                }
                tbodyTag.with(tr().with(
                        td().withText(key),
                        td().withText(valueText)
                ));
            }
        }
        tableTag.with(tbodyTag);
        var html = new HtmlBlock();
        html.setLiteral(tableTag.render());
        return html;
    }
}
