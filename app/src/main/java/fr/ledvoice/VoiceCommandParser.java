package fr.ledvoice;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class VoiceCommandParser {
    enum Type {
        TURN_ON,
        TURN_OFF,
        COLOR,
        SET_BRIGHTNESS,
        INCREASE_BRIGHTNESS,
        DECREASE_BRIGHTNESS,
        BREATHING,
        STOP_BREATHING,
        MODE_MUSIC,
        MODE_NORMAL,
        UNKNOWN
    }

    static final class Command {
        final Type type;
        final String colorName;
        final int value;

        private Command(Type type, String colorName, int value) {
            this.type = type;
            this.colorName = colorName;
            this.value = value;
        }

        static Command simple(Type type) {
            return new Command(type, null, 0);
        }

        static Command color(String name) {
            return new Command(Type.COLOR, name, 0);
        }

        static Command brightness(Type type, int value) {
            return new Command(type, null, value);
        }
    }

    private static final Pattern ABSOLUTE_BRIGHTNESS =
            Pattern.compile("(?:luminosite|lumiere) a (.+?)(?: pour ?cents?)?$");
    private static final Pattern RELATIVE_BRIGHTNESS =
            Pattern.compile("(?:augmente|baisse) (?:la )?(?:lumiere|luminosite) (?:a|de) (.+)$");
    private static final Pattern DIGITS = Pattern.compile("\\b(\\d{1,3})\\b");
    private static final Map<String, Integer> NUMBER_NAMES = createNumberNames();
    private static final int DEFAULT_STEP = 10;

    private VoiceCommandParser() {
    }

    static String normalize(String text) {
        String decomposed = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        String withoutAccents = decomposed.replaceAll("\\p{M}+", "");
        return withoutAccents.replaceAll("[^a-z0-9]+", " ").trim();
    }

    static Command parse(String transcript) {
        String text = normalize(transcript);
        if (text.isEmpty()) {
            return Command.simple(Type.UNKNOWN);
        }

        if (text.contains("mira coucou") || text.contains("mirakourou")) {
            return Command.simple(Type.BREATHING);
        }
        if (text.contains("arrete la respiration")
                || text.contains("arrete respiration")
                || text.contains("stop respiration")) {
            return Command.simple(Type.STOP_BREATHING);
        }
        if (text.contains("mode musique")) {
            return Command.simple(Type.MODE_MUSIC);
        }
        if (text.contains("mode normal")) {
            return Command.simple(Type.MODE_NORMAL);
        }

        boolean increase = text.contains("augmente la lumiere")
                || text.contains("augmente lumiere")
                || text.contains("augmente la luminosite");
        boolean decrease = text.contains("baisse la lumiere")
                || text.contains("baisse lumiere")
                || text.contains("baisse la luminosite");
        if (increase || decrease) {
            Matcher matcher = RELATIVE_BRIGHTNESS.matcher(text);
            if (matcher.find()) {
                Integer amount = parseNumber(matcher.group(1));
                if (amount == null || amount < 0 || amount > 100) {
                    return Command.simple(Type.UNKNOWN);
                }
                return Command.brightness(
                        increase ? Type.INCREASE_BRIGHTNESS : Type.DECREASE_BRIGHTNESS,
                        amount
                );
            }
            if (text.contains(" a ") || text.contains(" de ")) {
                return Command.simple(Type.UNKNOWN);
            }
            return Command.brightness(
                    increase ? Type.INCREASE_BRIGHTNESS : Type.DECREASE_BRIGHTNESS,
                    DEFAULT_STEP
            );
        }

        if (text.contains("lumiere au maximum") || text.contains("luminosite au maximum")) {
            return Command.brightness(Type.SET_BRIGHTNESS, 100);
        }
        if (text.contains("luminosite a ") || text.contains("lumiere a ")) {
            Matcher matcher = ABSOLUTE_BRIGHTNESS.matcher(text);
            if (matcher.find()) {
                Integer value = parseNumber(matcher.group(1));
                if (value != null && value >= 0 && value <= 100) {
                    return Command.brightness(Type.SET_BRIGHTNESS, value);
                }
            }
            return Command.simple(Type.UNKNOWN);
        }

        for (String color : new String[]{
                "violet", "rouge", "bleu", "vert", "orange", "blanc", "rose", "cyan"
        }) {
            if (text.contains(color)) {
                return Command.color(color);
            }
        }
        if (text.contains("eteins") || text.contains("eteint") || text.contains("eteindre")) {
            return Command.simple(Type.TURN_OFF);
        }
        if (text.contains("allume") || text.contains("allumer")) {
            return Command.simple(Type.TURN_ON);
        }
        return Command.simple(Type.UNKNOWN);
    }

    static List<String> grammar() {
        TreeSet<String> phrases = new TreeSet<>();
        phrases.add("[unk]");
        phrases.add("allume");
        phrases.add("allumer");
        phrases.add("allume le ruban");
        phrases.add("allume la lumière");
        phrases.add("allume la led");
        phrases.add("éteins");
        phrases.add("éteint");
        phrases.add("éteindre");
        phrases.add("éteins le ruban");
        phrases.add("éteins la lumière");
        phrases.add("éteins la led");
        phrases.add("baisse la lumière");
        phrases.add("baisse la luminosité");
        phrases.add("augmente la lumière");
        phrases.add("augmente la luminosité");
        phrases.add("lumière au maximum");
        phrases.add("luminosité au maximum");
        phrases.add("mode musique");
        phrases.add("mode normal");
        phrases.add("mira coucou");
        phrases.add("mirakourou");
        phrases.add("arrête la respiration");
        phrases.add("stop respiration");

        for (String color : new String[]{
                "violet", "rouge", "bleu", "vert", "orange", "blanc", "rose", "cyan"
        }) {
            String[] forms = color.equals("bleu")
                    ? new String[]{"bleu", "bleue", "bleus", "bleues"}
                    : new String[]{color};
            for (String form : forms) {
                phrases.add(form);
                phrases.add("mets le ruban en " + form);
                phrases.add("mets la lumière en " + form);
            }
        }

        for (Map.Entry<String, Integer> number : NUMBER_NAMES.entrySet()) {
            String name = number.getKey();
            String digits = String.valueOf(number.getValue());
            for (String amount : new String[]{name, digits}) {
                phrases.add("luminosité à " + amount + " pourcent");
                phrases.add("luminosité à " + amount + " pour cent");
                phrases.add("lumière à " + amount + " pourcent");
                phrases.add("lumière à " + amount + " pour cent");
                phrases.add("augmente la lumière à " + amount);
                phrases.add("augmente la lumière de " + amount);
                phrases.add("baisse la lumière à " + amount);
                phrases.add("baisse la lumière de " + amount);
            }
        }
        return new ArrayList<>(phrases);
    }

    private static Integer parseNumber(String phrase) {
        Matcher digitMatch = DIGITS.matcher(phrase);
        if (digitMatch.find()) {
            return Integer.parseInt(digitMatch.group(1));
        }
        String normalized = normalize(phrase)
                .replaceAll("(?: pour ?cents?)$", "")
                .trim();
        return NUMBER_NAMES.get(normalized);
    }

    private static Map<String, Integer> createNumberNames() {
        Map<String, Integer> names = new HashMap<>();
        String[] small = {
                "zero", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit",
                "neuf", "dix", "onze", "douze", "treize", "quatorze", "quinze", "seize"
        };
        for (int value = 0; value < small.length; value++) {
            names.put(small[value], value);
        }
        for (int value = 17; value <= 19; value++) {
            names.put("dix " + small[value - 10], value);
        }
        int[] tens = {20, 30, 40, 50, 60};
        String[] tensNames = {"vingt", "trente", "quarante", "cinquante", "soixante"};
        for (int index = 0; index < tens.length; index++) {
            int ten = tens[index];
            String name = tensNames[index];
            names.put(name, ten);
            for (int unit = 1; unit <= 9; unit++) {
                String suffix = unit == 1 ? " et un" : " " + small[unit];
                names.put(name + suffix, ten + unit);
            }
        }
        names.put("soixante et onze", 71);
        for (int value = 70; value <= 79; value++) {
            int remainder = value - 60;
            names.put("soixante " + (remainder == 11 ? "onze" : namesForSmall(remainder)), value);
        }
        names.put("quatre vingt", 80);
        for (int value = 81; value <= 89; value++) {
            names.put("quatre vingt " + small[value - 80], value);
        }
        for (int value = 90; value <= 99; value++) {
            int remainder = value - 80;
            String suffix = remainder <= 16 ? small[remainder] : "dix " + small[remainder - 10];
            names.put("quatre vingt " + suffix, value);
        }
        names.put("cent", 100);
        return names;
    }

    private static String namesForSmall(int value) {
        if (value <= 16) {
            return new String[]{
                    "zero", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit",
                    "neuf", "dix", "onze", "douze", "treize", "quatorze", "quinze", "seize"
            }[value];
        }
        return "dix " + namesForSmall(value - 10);
    }
}
