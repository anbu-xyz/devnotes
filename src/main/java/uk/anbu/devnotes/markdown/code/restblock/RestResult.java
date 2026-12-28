package uk.anbu.devnotes.markdown.code.restblock;

import java.util.List;
import java.util.Map;

/** The rows a REST block's request returned, saved so that the page is built from them on each view. */
public record RestResult(List<Map<String, Object>> rows, String fetchedAt) {
}
