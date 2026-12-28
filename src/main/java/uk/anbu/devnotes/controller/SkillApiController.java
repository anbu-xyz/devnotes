package uk.anbu.devnotes.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * The guide for agents, as built from {@code .agents/skills/data-pages/SKILL.md}, so that one working
 * anywhere gets the instructions that match this version.
 */
@RestController
@RequestMapping("/api/v1/skill")
@Tag(name = "Guide", description = "How to work with data pages")
public class SkillApiController {

    @GetMapping(produces = "text/markdown;charset=UTF-8")
    @Operation(operationId = "getSkill", summary = "Read how to work with data pages",
            description = "Read this first: finding pages, running and writing queries, errors, and how to "
                    + "verify the result.")
    public String skill() throws IOException {
        return new ClassPathResource("skill/SKILL.md").getContentAsString(StandardCharsets.UTF_8);
    }
}
