package uk.anbu.devnotes.mdtransform.tag;

import lombok.Builder;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.Image;
import org.commonmark.node.Node;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Slf4j
@Builder
public class LocalImageTransformer {

    /** The page's path in the docs folder. */
    private final String pageName;

    public void transform(Node current) {
        if (current instanceof Image image) {
            var markdownFilename =  pageName;
            if (markdownFilename == null) {
                markdownFilename = "";
            }
            String fileLocation = markdownFilename
                    .replaceAll("\\\\", "/") // Windows
                    .replaceFirst("/[^/]+$", ""); // Remove filename
            if (((Image) current).getDestination().startsWith("/plantumlContent?")) {
                // do nothing - this is to allow the plantuml renderer to render the image
            } else if (image.getDestination().startsWith("http://") || image.getDestination().startsWith("https://")) {
                image.setDestination(image.getDestination());
            } else if (fileLocation.isEmpty() || fileLocation.equals(markdownFilename)) { // If the file is in the root directory
                image.setDestination("/image?filename=" + URLEncoder.encode(image.getDestination(), StandardCharsets.UTF_8));
            } else if (image.getDestination().startsWith("/")) {
                image.setDestination("/image?filename=" + URLEncoder.encode(image.getDestination(), StandardCharsets.UTF_8));
            } else {
                image.setDestination("/image?filename=" + fileLocation + "/" + URLEncoder.encode(image.getDestination(), StandardCharsets.UTF_8));
            }
        }
        if (current.getNext() != null) {
            transform(current.getNext());
        }
        if (current.getFirstChild() != null) {
            transform(current.getFirstChild());
        }
    }
}
