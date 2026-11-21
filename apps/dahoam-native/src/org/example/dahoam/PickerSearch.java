package org.example.dahoam;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Immutable labels indexed once; queries match every word across name, room and ID. */
final class PickerSearch {
    private static final Pattern MARKS=Pattern.compile("\\p{M}+"), SEPARATORS=Pattern.compile("[^\\p{L}\\p{N}]+"),
            SPACE=Pattern.compile("\\s+");
    static final class Item {
        final String id, title, detail, name, index;
        Item(String id, String title, String detail) {
            this.id=id;
            this.title=title;
            this.detail=detail;
            name=normalize(title);
            index=name+" "+normalize(id+" "+detail)+" "+normalize((title+" "+detail).toLowerCase(Locale.GERMAN).replace("ä", "ae")
                    .replace("ö", "oe").replace("ü", "ue"));
        }
    }

    static String normalize(String value) {
        return SEPARATORS.matcher(MARKS.matcher(Normalizer.normalize(value.toLowerCase(Locale.GERMAN).replace("ß", "ss"),
                Normalizer.Form.NFD)).replaceAll("")).replaceAll(" ").trim();
    }

    static List<Item> find(List<Item> items, String query) {
        String needle=normalize(query);
        if (needle.isEmpty()) return new ArrayList<>(items);
        String[] words=SPACE.split(needle);
        List<Item> result=new ArrayList<>();
        for (Item item:items) {
            boolean match=true;
            for (String word:words) if (!item.index.contains(word)) {
                match=false;
                break;
            }
            if (match) result.add(item);
        }
        result.sort(Comparator.<Item>comparingInt(i->i.name.equals(needle)?0:i.name.startsWith(needle)?1:i.name.contains(needle)?2:3)
                .thenComparing(i->i.name).thenComparing(i->i.id));
        return result;
    }
}
