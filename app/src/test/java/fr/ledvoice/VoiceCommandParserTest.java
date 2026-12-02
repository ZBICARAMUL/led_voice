package fr.ledvoice;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class VoiceCommandParserTest {
    @Test
    public void parsesBasicCommandsAndColors() {
        assertEquals(
                VoiceCommandParser.Type.TURN_ON,
                VoiceCommandParser.parse("allume").type
        );
        assertEquals(
                VoiceCommandParser.Type.TURN_OFF,
                VoiceCommandParser.parse("éteins").type
        );
        VoiceCommandParser.Command color = VoiceCommandParser.parse("mets le ruban en violet");
        assertEquals(VoiceCommandParser.Type.COLOR, color.type);
        assertEquals("violet", color.colorName);

        VoiceCommandParser.Command orange = VoiceCommandParser.parse("orange");
        assertEquals(VoiceCommandParser.Type.COLOR, orange.type);
        assertEquals("orange", orange.colorName);
    }

    @Test
    public void parsesAbsoluteAndRelativeBrightness() {
        VoiceCommandParser.Command absolute =
                VoiceCommandParser.parse("luminosité à 30 pourcent");
        assertEquals(VoiceCommandParser.Type.SET_BRIGHTNESS, absolute.type);
        assertEquals(30, absolute.value);

        VoiceCommandParser.Command relative =
                VoiceCommandParser.parse("augmente la lumière à vingt");
        assertEquals(VoiceCommandParser.Type.INCREASE_BRIGHTNESS, relative.type);
        assertEquals(20, relative.value);
    }

    @Test
    public void recognizesBreathingAndUnavailableMusicMode() {
        assertEquals(
                VoiceCommandParser.Type.BREATHING,
                VoiceCommandParser.parse("mirakourou").type
        );
        assertEquals(
                VoiceCommandParser.Type.MODE_MUSIC,
                VoiceCommandParser.parse("mode musique").type
        );
    }

    @Test
    public void parsesFrenchSpokenBrightnessAndDefaultStep() {
        VoiceCommandParser.Command absolute =
                VoiceCommandParser.parse("luminosité à soixante dix pourcent");
        assertEquals(VoiceCommandParser.Type.SET_BRIGHTNESS, absolute.type);
        assertEquals(70, absolute.value);

        VoiceCommandParser.Command relative =
                VoiceCommandParser.parse("baisse la lumière");
        assertEquals(VoiceCommandParser.Type.DECREASE_BRIGHTNESS, relative.type);
        assertEquals(10, relative.value);
    }

    @Test
    public void grammarIncludesCoreCommandsAndBrightnessPhrases() {
        List<String> grammar = VoiceCommandParser.grammar();
        assertTrue(grammar.contains("[unk]"));
        assertTrue(grammar.contains("allume"));
        assertTrue(grammar.contains("allume la lumière"));
        assertTrue(grammar.contains("luminosité à soixante dix pourcent"));
        assertTrue(grammar.contains("baisse la lumière à 20"));
        assertTrue(grammar.contains("mets la lumière en bleue"));
        assertTrue(grammar.contains("orange"));
        assertEquals(
                "bleu",
                VoiceCommandParser.parse("mets la lumière en bleue").colorName
        );
    }

}
