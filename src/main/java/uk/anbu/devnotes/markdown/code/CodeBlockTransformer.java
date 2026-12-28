package uk.anbu.devnotes.markdown.code;

import uk.anbu.devnotes.mdtransform.BlockHandler;
import uk.anbu.devnotes.mdtransform.BlockTransform;
import uk.anbu.devnotes.util.DocsPaths;
import uk.anbu.devnotes.mdtransform.block.ParameterBlockTranslator;
import uk.anbu.devnotes.mdtransform.block.TodoBlockTranslator;
import uk.anbu.devnotes.mdtransform.block.ExcalidrawBlockTranslator;
import uk.anbu.devnotes.mdtransform.block.MermaidBlockTranslator;
import lombok.Builder;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Image;
import org.commonmark.node.Node;
import uk.anbu.devnotes.module.GroovyRenderer;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.service.DatasourceConfigResolver;
import uk.anbu.devnotes.service.ExchangeRateService;
import uk.anbu.devnotes.types.MarkdownFile;
import uk.anbu.devnotes.mdtransform.block.ParameterRegistry;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

import static uk.anbu.devnotes.util.FileBasedCache.generateCacheFileName;
import static uk.anbu.devnotes.util.FileBasedCache.generateHash;

@Slf4j
@Builder
public class CodeBlockTransformer {

    private final MarkdownFile markdownFile;
    private final GroovyRenderer groovyRenderer;
    private final DatasourceConfigResolver dataSourceConfigResolver;
    private final ConfigService configService;
    private final ParameterRegistry parameterRegistry;
    private final DatabaseMetadataBlockTranslator databaseMetadataBlockTranslator;
    private final ExchangeRateService exchangeRateService;

    public void transform(Node document) {
        new BlockTransform(handlers()).apply(document);
    }

    private List<BlockHandler> handlers() {
        var docsDirectory = configService == null ? null : configService.getDocsDirectory();
        return List.of(
                groovyExec(),
                data(),
                new ParameterBlockTranslator(parameterRegistry),
                new MermaidBlockTranslator(),
                new ExcalidrawBlockTranslator(file -> DocsPaths.resolve(Path.of(docsDirectory), file)),
                plantUml(),
                databaseMetadataBlockTranslator != null
                        ? databaseMetadataBlockTranslator
                        : new DatabaseMetadataBlockTranslator(),
                new TodoBlockTranslator(),
                rest());
    }

    private BlockHandler groovyExec() {
        return new BlockHandler() {
            @Override
            public String type() {
                return "groovy-exec";
            }

            @Override
            public Optional<Node> html(FencedCodeBlock block) {
                return groovyRenderer.renderResultWrapped(block,
                        generateCacheFileName(markdownFile, block.getLiteral()), generateHash(block.getLiteral()));
            }

            @Override
            public boolean afterSource() {
                return true;
            }

            @Override
            public String errorSubject() {
                return "Groovy result";
            }
        };
    }

    private BlockHandler data() {
        return new BlockHandler() {
            @Override
            public String type() {
                return "data";
            }

            @Override
            public Optional<Node> html(FencedCodeBlock block) {
                return new DataBlockTranslator(dataSourceConfigResolver, configService, parameterRegistry,
                        exchangeRateService).renderDataBlock(block.getLiteral(), markdownFile);
            }

            @Override
            public String errorSubject() {
                return "SQL result";
            }
        };
    }

    private BlockHandler rest() {
        return new BlockHandler() {
            @Override
            public String type() {
                return "rest";
            }

            @Override
            public Optional<Node> html(FencedCodeBlock block) {
                return new RestBlockTranslator().translate(block.getLiteral(), markdownFile);
            }
        };
    }

    private BlockHandler plantUml() {
        return new BlockHandler() {
            @Override
            public String type() {
                return "plantuml";
            }

            @Override
            public boolean handles(String info) {
                return info.matches("plantuml(\\([^)]*\\))?");
            }

            @Override
            public Optional<Node> html(FencedCodeBlock block) {
                var url = "/plantumlContent?content=" + URLEncoder.encode(block.getLiteral(), StandardCharsets.UTF_8);
                log.info("Rendering plantuml: {}", url);
                return Optional.of(new Image(url, "plantuml"));
            }

            @Override
            public boolean afterSource() {
                return true;
            }
        };
    }
}
