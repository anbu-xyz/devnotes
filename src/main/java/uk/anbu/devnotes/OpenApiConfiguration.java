package uk.anbu.devnotes;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfiguration {

    @Bean
    public OpenAPI devnotesOpenApi() {
        return new OpenAPI().info(new Info()
                .title("devnotes")
                .version("v1")
                .description("Manage the user's todo list in devnotes, a personal markdown notes app. "
                        + "Look items up with listTodos to get their ids before changing them."));
    }
}
