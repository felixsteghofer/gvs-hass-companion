package org.example.dahoam;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** A bounded, validated file copy; does not change the active bell preferences. */
final class BellAsset {
    static final int MAX_SIZE=16*1024*1024, CHUNK=48*1024;
    interface Chunks {
        byte[] read(int offset, int expected) throws Exception;
    }

    interface Validator {
        void validate(File file) throws Exception;
    }

    static final class InvalidAudio extends IOException {
        InvalidAudio(Exception cause) {
            super(cause);
        }
    }

    static final class Result {
        final File file;
        final boolean created;
        Result(File file, boolean created) {
            this.file=file;
            this.created=created;
        }
    }

    static String sha(File file) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try (InputStream in=new FileInputStream(file)) {
            byte[] buffer=new byte[16384];
            int count;
            while ((count=in.read(buffer))!=-1) digest.update(buffer, 0, count);
        }
        StringBuilder value=new StringBuilder();
        for (byte b:digest.digest()) value.append(String.format(Locale.ROOT, "%02x", b&255));
        return value.toString();
    }

    private static void check(BooleanSupplier current) throws IOException {
        if (!current.getAsBoolean()) throw new IOException("Session changed");
    }

    private static void validate(Validator validator, File file) throws InvalidAudio {
        try {
            validator.validate(file);
        } catch (Exception invalid) {
            throw new InvalidAudio(invalid);
        }
    }

    static Result obtain(File directory, JSONObject asset, Chunks chunks, Validator validator, BooleanSupplier current) throws Exception {
        String hash=asset.getString("sha256");
        int size=asset.getInt("size");
        if (!hash.matches("[a-f0-9]{64}")||size<1||size>MAX_SIZE||asset.getString("name")
                .length()>160) throw new IOException("Invalid asset");
        check(current);
        File target=new File(directory, "bell-"+hash.substring(0, 32)+".audio");
        if (target.isFile()&&target.length()==size&&sha(target).equals(hash)) {
            validate(validator, target);
            check(current);
            return new Result(target, false);
        }
        File temporary=new File(directory, "bell-download-"+UUID.randomUUID()+".part");
        try {
            try (FileOutputStream out=new FileOutputStream(temporary)) {
                for (int offset=0;offset<size;offset+=CHUNK) {
                    check(current);
                    int expected=Math.min(CHUNK, size-offset);
                    byte[] bytes=chunks.read(offset, expected);
                    check(current);
                    if (bytes==null||bytes.length!=expected) throw new IOException("Invalid chunk");
                    out.write(bytes);
                }
                out.getFD().sync();
            }
            if (temporary.length()!=size||!sha(temporary).equals(hash)) throw new IOException("Audio hash mismatch");
            validate(validator, temporary);
            check(current);
            if (!temporary.renameTo(target)) throw new IOException("Audio could not be stored");
            return new Result(target, true);
        } finally {
            temporary.delete();
        }
    }
}
