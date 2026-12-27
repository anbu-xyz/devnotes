package uk.anbu.devnotes.types;

import java.util.List;

/**
 * @param matches        matching lines to display; empty when only a plain preview is available
 * @param hiddenMatches  number of further matching lines left out of {@code matches}
 */
public record SearchResult(String fileName, String preview, List<SearchMatch> matches, int hiddenMatches) {

    public SearchResult(String fileName, String preview) {
        this(fileName, preview, List.of(), 0);
    }
}
