package uk.anbu.devnotes;

import uk.anbu.devnotes.scripting.ScriptEnvironment;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import uk.anbu.devnotes.markdown.code.DatabaseMetadataBlockTranslator;
import uk.anbu.devnotes.module.GroovyRenderer;
import uk.anbu.devnotes.module.MarkdownRenderer;
import uk.anbu.devnotes.module.SlidesRenderer;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.service.ExchangeRateService;

@Configuration
public class DevnotesContext {
    @Bean
    MarkdownRenderer markdownRenderer(ConfigService configService,
                                      ExchangeRateService exchangeRateService,
                                      ScriptEnvironment scripts) {
        GroovyRenderer groovyExecutor = new GroovyRenderer(configService::getChromeDriverLocation, scripts);
        return new MarkdownRenderer(
                groovyExecutor,
                configService::getDataSourceConfig,
                configService,
                new DatabaseMetadataBlockTranslator(),
                exchangeRateService
        );
    }

    @Bean
    SlidesRenderer slidesRenderer(MarkdownRenderer markdownRenderer) {
        return new SlidesRenderer(markdownRenderer);
    }
}