package uk.anbu.devnotes.types;

import java.util.List;

/** A matching line of a file, split into plain and highlighted segments. */
public record SearchMatch(long lineNumber, List<Segment> segments) {

    public record Segment(String text, boolean highlighted) {
    }
}
