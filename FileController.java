package com.technova;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/files")
public class FileController {
    private static final Pattern CLIENT = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    private static final Pattern ID = Pattern.compile("^[0-9a-f-]{36}$");

    private final FileService files;

    public FileController(FileService files) { this.files = files; }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(@RequestHeader(value = "X-Client-Id", required = false) String client, @RequestParam("file") MultipartFile file) {
        if (client == null || !CLIENT.matcher(client).matches()) return ChatController.err(HttpStatus.BAD_REQUEST, "Missing client id.");
        try {
            return ResponseEntity.ok(files.upload(client, file.getOriginalFilename(), file.getBytes()));
        } catch (IllegalArgumentException e) {
            return ChatController.err(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
        } catch (IOException e) {
            return ChatController.err(HttpStatus.BAD_REQUEST, "The file could not be read.");
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@RequestHeader(value = "X-Client-Id", required = false) String client, @PathVariable String id) {
        if (client == null || !CLIENT.matcher(client).matches() || !ID.matcher(id).matches()) return ChatController.err(HttpStatus.BAD_REQUEST, "Invalid request.");
        files.delete(client, id);
        return ResponseEntity.noContent().build();
    }
}
