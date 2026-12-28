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
                .description("For data pages, read the guide from getSkill first. "
                        + "Manage the user's todo list in devnotes, a personal markdown notes app. "
                        + "Look items up with listTodos to get their ids before changing them. "
                        + "Also answer questions about the user's data: find pages with listDataPages, read "
                        + "their queries with getDataPage, and fetch rows with getDataResults. When no block answers "
                        + "a question, add one with addDataBlock, change one with changeDataBlock, or start a "
                        + "page with createDataPage; datasources come from listDatasources. "
                        + "For database structure, to write SQL or analyse code, read the schema pages with "
                        + "listSchemaPages and getSchemaPage, check them with diffSchemaPage and update them "
                        + "with syncSchemaPage. Ask for the datasource and schema names; do not guess them."));
    }
}
