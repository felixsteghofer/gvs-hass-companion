package org.example.dahoam;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;

final class BellAssetTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void run() throws Exception {
        Path dir=Files.createTempDirectory("dahoam-bell-");
        try {
            byte[] data=new byte[BellAsset.CHUNK+3];
            new Random(1).nextBytes(data);
            Path source=dir.resolve("source");
            Files.write(source, data);
            JSONObject asset=new JSONObject().put("sha256", BellAsset.sha(source.toFile())).put("size", data.length)
                    .put("name", "chime.mp3");
            AtomicInteger calls=new AtomicInteger();
            BellAsset.Chunks chunks=(offset, expected)->{
                calls.incrementAndGet();
                return Arrays.copyOfRange(data, offset, offset+expected);
            };
            BellAsset.Result result=BellAsset.obtain(dir.toFile(), asset, chunks, file->{
                check(Arrays.equals(Files.readAllBytes(file.toPath()), data), "Validate complete audio before installation");
            }, ()->true);
            check(result.created&&calls.get()==2&&Arrays.equals(Files.readAllBytes(result.file.toPath()), data),
                    "Sequential bounded chunks install complete audio");
            BellAsset.Result cached=BellAsset.obtain(dir.toFile(), asset, (o, n)->{
                throw new AssertionError("Cached asset downloaded");
            }, file->{}, ()->true);
            check(!cached.created&&cached.file.equals(result.file), "Validated existing asset reused");
            Files.delete(result.file.toPath());
            for (int kind=0;kind<4;kind++) {
                final int failure=kind;
                boolean rejected=false;
                try {
                    BellAsset.obtain(dir.toFile(), asset, (offset, expected)->{
                        if (failure==0) return new byte[expected-1];
                        if (failure==1) return new byte[expected+1];
                        if (failure==2) return new byte[expected];
                        return Arrays.copyOfRange(data, offset, offset+expected);
                    }, file->{
                        if (failure==3) throw new IOException("Unsupported audio");
                    }, ()->true);
                } catch (Exception expected) {
                    rejected=true;
                }
                check(rejected, "Short/oversized/corrupt/unsupported audio rejected");
                try (java.util.stream.Stream<Path> paths=Files.list(dir)) {
                    check(paths.noneMatch(p->p.toString().endsWith(".part")||p.toString().endsWith(".audio")),
                            "Failure leaves no active replacement or temporary file");
                }
            }
            AtomicBoolean current=new AtomicBoolean(true);
            boolean cancelled=false;
            try {
                BellAsset.obtain(dir.toFile(), asset, (offset, n)->{
                    current.set(false);
                    return Arrays.copyOfRange(data, offset, offset+n);
                }, file->{}, current::get);
            } catch (IOException expected) {
                cancelled=true;
            }
            check(cancelled, "Profile/session change aborts before installation");
            for (JSONObject invalid:Arrays.asList(new JSONObject(asset.toString()).put("size", BellAsset.MAX_SIZE+1),
                    new JSONObject(asset.toString()).put("sha256", "../secret"))) {
                boolean rejected=false;
                try {
                    BellAsset.obtain(dir.toFile(), invalid, chunks, file->{}, ()->true);
                } catch (Exception expected) {
                    rejected=true;
                }
                check(rejected, "Asset bounds and path integrity checked");
            }
        } finally {
            try (java.util.stream.Stream<Path> paths=Files.list(dir)) {
                for (Path path:(Iterable<Path>) paths::iterator) Files.deleteIfExists(path);
            }
            Files.delete(dir);
        }
    }
}
