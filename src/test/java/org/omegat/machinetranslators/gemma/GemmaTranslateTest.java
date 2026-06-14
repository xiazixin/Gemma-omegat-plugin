package org.omegat.machinetranslators.gemma;

import static org.junit.Assert.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.BeforeClass;
import org.junit.Test;

import org.omegat.core.machinetranslators.MachineTranslateError;
import org.omegat.util.Language;
import org.omegat.util.Preferences;

public class GemmaTranslateTest {

    @BeforeClass
    public static void initPreferences() {
        Preferences.init();
    }

    @Test
    public void createJsonRequest() throws Exception {
        Preferences.setPreference(GemmaTranslate.PROPERTY_MODEL, "gemma-4-31b-it");

        GemmaTranslate translate = new GemmaTranslate();
        String json = translate.createJsonRequest(new Language("EN"), new Language("DE"), "Hello world");

        String expected = "{"
            + "\"contents\":["
            + "{\"parts\":[{\"text\":\"Hello world\"}],\"role\":\"user\"}],"
            + "\"generationConfig\":{\"temperature\":0.0},"
            + "\"systemInstruction\":{\"parts\":[{\"text\":\"You are a professional translation engine for OmegaT. Translate from en to de. Preserve tags, placeholders, and line breaks. Return only the translated text.\"}]}}";

        ObjectMapper mapper = new ObjectMapper();
        assertEquals(mapper.readTree(expected), mapper.readTree(json));
    }

    @Test
    public void extractTranslation() throws MachineTranslateError {
        GemmaTranslate translate = new GemmaTranslate();
        String json = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hallo Welt\"}]}}]}";

        assertEquals("Hallo Welt", translate.extractTranslation(json));
    }

    @Test(expected = MachineTranslateError.class)
    public void extractTranslationMissingChoiceFails() throws MachineTranslateError {
        GemmaTranslate translate = new GemmaTranslate();
        translate.extractTranslation("{\"id\":\"abc\"}");
    }
}
