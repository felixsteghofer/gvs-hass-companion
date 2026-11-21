package org.example.dahoam;
import org.json.*;
final class Store {
    Store(android.content.Context c) {}

    JSONObject read(String path) {
        throw new AssertionError("No fixtures permitted");
    }

    void write(String path, JSONObject value) {
        throw new AssertionError("No commands permitted");
    }
}
