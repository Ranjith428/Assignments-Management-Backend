package com.example.lms.service;

import com.example.lms.exception.ApiException;
import com.lowagie.text.exceptions.BadPasswordException;
import com.lowagie.text.pdf.PdfReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.poi.poifs.filesystem.DocumentInputStream;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

/** PDF / DOC / DOCX, at most 10 MB, and not empty, corrupted or password-protected. */
final class AssignmentFileValidator {
    private AssignmentFileValidator() {}

    record Checked(String name, byte[] bytes) {}

    private static final long MAX_FILE = 10L * 1024 * 1024;
    private static final String TYPE = "This file type is not supported. Upload a PDF, DOC or DOCX file.";
    private static final String LOCKED = "This file is password-protected. Upload a different file.";
    private static final String CORRUPT = "This file is corrupted. Upload a different file.";

    static Checked check(MultipartFile file) {
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("");
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        if (name.length() > 200) name = name.substring(name.length() - 200);
        String lower = name.toLowerCase(Locale.ROOT);
        if (!(lower.endsWith(".pdf") || lower.endsWith(".doc") || lower.endsWith(".docx"))) throw bad(TYPE);
        if (file.getSize() > MAX_FILE) throw bad("The file is larger than 10 MB. Upload a smaller file.");
        if (file.isEmpty()) throw bad("This file is empty. Upload a different file.");
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ApiException("The file could not be uploaded. Try again.", HttpStatus.INTERNAL_SERVER_ERROR);
        }
        try {
            if (lower.endsWith(".pdf")) pdf(bytes);
            else if (lower.endsWith(".doc")) doc(bytes);
            else docx(bytes);
        } catch (ApiException e) {
            throw e;
        } catch (BadPasswordException e) {
            throw bad(LOCKED);
        } catch (Exception e) {
            throw bad(CORRUPT);
        }
        return new Checked(name, bytes);
    }

    private static void pdf(byte[] b) throws IOException {
        if (!starts(b, 0x25, 0x50, 0x44, 0x46)) throw bad(TYPE);
        PdfReader reader = new PdfReader(b);
        try {
            if (reader.getNumberOfPages() < 1) throw bad(CORRUPT);
        } finally {
            reader.close();
        }
    }

    private static void doc(byte[] b) throws IOException {
        if (!starts(b, 0xD0, 0xCF, 0x11, 0xE0)) throw bad(TYPE);
        try (POIFSFileSystem fs = new POIFSFileSystem(new ByteArrayInputStream(b))) {
            if (fs.getRoot().hasEntry("EncryptedPackage")) throw bad(LOCKED);
            if (!fs.getRoot().hasEntry("WordDocument")) throw bad(CORRUPT);
            try (DocumentInputStream in = fs.createDocumentInputStream("WordDocument")) {
                byte[] header = in.readNBytes(12);
                if (header.length < 12) throw bad(CORRUPT);
                if ((header[11] & 0x01) != 0) throw bad(LOCKED); // fEncrypted flag
            }
        }
    }

    private static void docx(byte[] b) throws IOException {
        // Word wraps a password-protected .docx in an OLE container
        if (starts(b, 0xD0, 0xCF, 0x11, 0xE0)) throw bad(LOCKED);
        if (!starts(b, 0x50, 0x4B, 0x03, 0x04)) throw bad(TYPE);
        boolean hasDocument = false;
        long total = 0;
        byte[] buffer = new byte[8192];
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(b))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                hasDocument |= "word/document.xml".equals(entry.getName());
                for (int n = zip.read(buffer); n > 0; n = zip.read(buffer)) {
                    if ((total += n) > 200L * 1024 * 1024) throw bad(CORRUPT);
                }
            }
        }
        if (!hasDocument) throw bad(CORRUPT);
    }

    private static boolean starts(byte[] b, int... magic) {
        if (b.length < magic.length) return false;
        for (int i = 0; i < magic.length; i++) if ((b[i] & 0xFF) != magic[i]) return false;
        return true;
    }

    private static ApiException bad(String m) { return new ApiException(m, HttpStatus.BAD_REQUEST); }
}
