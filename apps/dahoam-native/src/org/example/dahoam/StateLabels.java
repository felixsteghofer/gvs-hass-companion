package org.example.dahoam;
/** Display labels only; transport and conditions continue to use HA's original state. */
final class StateLabels {
    static String display(String raw) {
        switch (raw) {
            case "recording":
                return "Aufnahme";
            case "streaming":
                return "Liveübertragung";
            case "heat_cool":
                return "Heizen / Kühlen";
            case "dry":
            case "drying":
                return "Entfeuchten";
            case "fan_only":
                return "Nur Lüften";
            case "eco":
            case "economy":
                return "Sparen";
            case "standby":
                return "Standby";
            case "building_protection":
            case "frost_protection":
                return "Frostschutz";
            case "boost":
                return "Boost";
            case "home":
                return "Zuhause";
            case "night":
                return "Nacht";
            case "comfort":
                return "Komfort";
            case "forward":
                return "Vorwärts";
            case "reverse":
                return "Rückwärts";
            case "sleep":
                return "Schlafen";
            case "away":
                return "Abwesend";
            case "on":
                return "Ein";
            case "off":
                return "Aus";
            case "open":
                return "Geöffnet";
            case "closed":
                return "Geschlossen";
            case "opening":
                return "Öffnet …";
            case "closing":
                return "Schließt …";
            case "heat":
            case "heating":
                return "Heizen";
            case "cool":
            case "cooling":
                return "Kühlen";
            case "auto":
                return "Automatisch";
            case "idle":
                return "Bereit";
            case "playing":
                return "Wiedergabe";
            case "paused":
                return "Pausiert";
            case "docked":
                return "An der Station";
            case "returning":
                return "Fährt zur Station";
            case "cleaning":
                return "Reinigt";
            case "mowing":
                return "Mäht";
            case "unavailable":
                return "Nicht verfügbar";
            case "unknown":
                return "Unbekannt";
            case "sunny":
                return "Sonnig";
            case "cloudy":
                return "Bewölkt";
            case "partlycloudy":
                return "Teilweise bewölkt";
            case "rainy":
                return "Regen";
            case "snowy":
                return "Schnee";
            case "clear-night":
                return "Klare Nacht";
            case "pouring":
                return "Starkregen";
            case "fog":
                return "Nebel";
            case "windy":
                return "Windig";
            default:
                return raw;
        }
    }
}
