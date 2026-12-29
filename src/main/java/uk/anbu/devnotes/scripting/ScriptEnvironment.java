package uk.anbu.devnotes.scripting;

import groovy.lang.Binding;
import groovy.lang.GroovyShell;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import uk.anbu.devnotes.service.ConfigService;

/** What every Groovy script run by the application is given. All shells are made here. */
@Slf4j
@Component
public class ScriptEnvironment {

    public static final String VARIABLE = "globalConfig";

    private final GlobalConfig globalConfig;

    public ScriptEnvironment(ConfigService configService) {
        this.globalConfig = new GlobalConfig(configService);
    }

    /** A new shell with the given variables and {@code globalConfig}. */
    public GroovyShell shell(Binding binding) {
        binding.setVariable(VARIABLE, globalConfig);
        return new GroovyShell(binding);
    }

    /** The script's result as text, empty when it has none. */
    public String evaluate(String script) {
        log.trace("Script source:\n{}", script);
        var result = shell(new Binding()).evaluate(script);
        return result != null ? result.toString() : "";
    }
}
