package com.scan2play.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

/**
 * One line for the DJ about what a click did, its words worked out already: the panel's note when the page loads again, or the plain
 * text forms.js shows when it sent the form in the background.
 */
final class PanelLine {

    private PanelLine() {
    }

    static DjSessionHelper.Note note(String line) {
        return new DjSessionHelper.Note("history.restore.all.said", line, false);
    }

    static ResponseEntity<String> answer(String line) {
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8)).body(line);
    }
}
