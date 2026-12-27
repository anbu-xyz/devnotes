package uk.anbu.devnotes.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import uk.anbu.devnotes.util.DocsPaths;

@RestControllerAdvice
public class OutsideDocsAdvice {

    @ExceptionHandler(DocsPaths.OutsideDocsException.class)
    public ResponseEntity<String> outsideDocs(DocsPaths.OutsideDocsException e) {
        return ResponseEntity.badRequest().body(e.getMessage());
    }
}
