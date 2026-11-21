package org.example.dahoam;
import java.util.*;
final class PickerSearchTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() {
        PickerSearch.Item light=new PickerSearch.Item("ha:light.office_ceiling", "Deckenlicht",
                "Büro · Home Assistant · light.office_ceiling"),
                other=new PickerSearch.Item("ha:light.office_desk", "Deckenlicht", "Wohnzimmer · light.office_desk");
        List<PickerSearch.Item> choices=Arrays.asList(other, light, new PickerSearch.Item("knx:1.2", "Bürolampe", "Obergeschoss · KNX"));
        check(PickerSearch.find(choices, "decken buro").equals(Arrays.asList(light)), "AND query disambiguates duplicate names by room");
        check(PickerSearch.find(choices, "BÜRO").size()==2&&PickerSearch.find(choices, "buero").size()==2,
                "Case, accents and German transliteration");
        check(PickerSearch.find(choices, "office_ceiling").equals(Arrays.asList(light)), "Entity ID search");
        check(PickerSearch.find(choices, " KNX 1.2 ").size()==1, "Transport and local object identity");
        check(PickerSearch.find(choices, "missing").isEmpty(), "No matches stay empty");
        check(PickerSearch.find(choices, "").equals(choices), "Clearing search restores all choices and original order");
        List<PickerSearch.Item> many=new ArrayList<>(choices);
        for (int i=0;i<4000;i++) many.add(new PickerSearch.Item("ha:sensor.test_"+i, "Test "+i, "Sensor"));
        check(PickerSearch.find(many, "test_3999").size()==1, "Large inventory includes final match");
        check(choices.size()==3&&many.size()==4003, "Searching leaves source inventory unchanged");
    }
}
