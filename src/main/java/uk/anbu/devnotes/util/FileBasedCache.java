package uk.anbu.devnotes.util;

import uk.anbu.devnotes.mdtransform.ContentHash;
import lombok.extern.slf4j.Slf4j;
import uk.anbu.devnotes.types.MarkdownFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Slf4j
public class FileBasedCache {

    public static String generateCacheFileName(MarkdownFile markdownFile, String scriptText) {
        String hash = generateHash(scriptText);
        var fileName = Paths.get(markdownFile.fileName()).getFileName().toString();
        var generatedFileName = fileName.replaceFirst("[.][^.]+$", "") + "." + hash + ".output";
        return markdownFile.fullPath().getParent().resolve(generatedFileName).toString();
    }

    public static String generateHash(String input) {
        return ContentHash.of(input);
    }

    public static String readFromFile(Path outputFile, String outputFileName) {
        String output;
        try {
            output = Files.readString(outputFile);
            log.info("Using existing output file: {}", outputFileName);
        } catch (IOException e) {
            log.error("Error reading existing output file: {}", outputFileName, e);
            output = "Error: Unable to read existing output file";
        }
        return output;
    }

    public static void saveOutput(Path outputFile, String content) {
        try {
            Files.createDirectories(outputFile.getParent());
            Files.write(outputFile, content.getBytes());
        } catch (IOException e) {
            log.error("Error saving output file", e);
        }
    }

}
