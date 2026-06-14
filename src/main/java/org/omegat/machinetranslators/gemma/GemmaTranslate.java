package org.omegat.machinetranslators.gemma;

import java.awt.Window;
import java.nio.charset.StandardCharsets;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.omegat.core.machinetranslators.BaseCachedTranslate;
import org.omegat.core.machinetranslators.MachineTranslateError;
import org.omegat.gui.exttrans.MTConfigDialog;
import org.omegat.util.HttpConnectionUtils;
import org.omegat.util.Language;
import org.omegat.util.Log;
import org.omegat.util.Preferences;

@SuppressWarnings("unused")
public class GemmaTranslate extends BaseCachedTranslate {

    public static final String ALLOW_GEMMA_TRANSLATE = "allow_gemma_translate";
    public static final String PROPERTY_API_KEY = "gemma.api.key";
    public static final String PROPERTY_MODEL = "gemma.api.model";
    public static final String PROPERTY_URL = "gemma.api.url";
    private static final String AI_STUDIO_API_KEYS_URL = "https://aistudio.google.com/api-keys";

    private static final String DEFAULT_MODEL = "gemma-4-31b-it";
    private static final String DEFAULT_URL = "https://generativelanguage.googleapis.com/v1beta";
    private static final long RESPONSE_TIMEOUT_MS = 60_000L;
    private static final String GENERATE_CONTENT_SUFFIX = ":generateContent";
    private static final String BUNDLE_BASENAME = "org.omegat.machinetranslators.gemma.Bundle";
    private static final ResourceBundle BUNDLE = ResourceBundle.getBundle(BUNDLE_BASENAME);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ExecutorService REQUEST_EXECUTOR = Executors.newCachedThreadPool(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "gemma-translate");
            thread.setDaemon(true);
            return thread;
        }
    });

    public GemmaTranslate() {
        super();
    }

    @Override
    protected String getPreferenceName() {
        return ALLOW_GEMMA_TRANSLATE;
    }

    @Override
    public String getName() {
        return BUNDLE.getString("MT_ENGINE_GEMMA");
    }

    @Override
    public boolean isConfigurable() {
        return true;
    }

    @Override
    protected String translate(Language sLang, Language tLang, String text) throws Exception {
        String apiKey = getApiKey();
        if (apiKey == null || apiKey.isEmpty()) {
            throw new MachineTranslateError(BUNDLE.getString("MT_ENGINE_GEMMA_API_KEY_NOT_CONFIGURED"));
        }

        String request = createJsonRequest(sLang, tLang, text);
        String requestUrl = buildRequestUrl(apiKey);

        CompletableFuture<String> future = CompletableFuture.supplyAsync(() -> {
            try {
                return fetchTranslation(requestUrl, request, text);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, REQUEST_EXECUTOR);

        try {
            return future.get(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new MachineTranslateError(BUNDLE.getString("MT_ENGINE_GEMMA_TIMEOUT"));
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            // Unwrap CompletionException to reach the real cause
            if (cause instanceof CompletionException && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof MachineTranslateError) {
                throw (MachineTranslateError) cause;
            }
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            String message = cause != null && cause.getMessage() != null
                    ? cause.getMessage()
                    : BUNDLE.getString("MT_ENGINE_GEMMA_BAD_RESPONSE");
            throw new MachineTranslateError(message);
        }
    }

    @Override
    public void showConfigurationUI(Window parent) {
        MTConfigDialog dialog = new MTConfigDialog(parent, getName()) {
            @Override
            protected void onConfirm() {
                boolean temporary = panel.temporaryCheckBox.isSelected();
                String apiKey = panel.valueField1.getText().trim();
                String model = panel.valueField2.getText().trim();

                setCredential(PROPERTY_API_KEY, apiKey, temporary);
                Preferences.setPreference(PROPERTY_MODEL, model);
                clearCache();
            }
        };

        dialog.panel.valueLabel1.setText(BUNDLE.getString("MT_ENGINE_GEMMA_API_KEY_LABEL"));
        dialog.panel.valueField1.setText(getApiKey());
        dialog.panel.valueField1.setToolTipText(AI_STUDIO_API_KEYS_URL);
        dialog.panel.temporaryCheckBox.setSelected(isCredentialStoredTemporarily(PROPERTY_API_KEY) || getApiKey().isEmpty());

        dialog.panel.valueLabel2.setText(BUNDLE.getString("MT_ENGINE_GEMMA_MODEL_LABEL"));
        dialog.panel.valueField2.setText(getModel());

        dialog.show();
    }

    protected String createJsonRequest(Language sLang, Language tLang, String text) throws JsonProcessingException {
        Map<String, Object> request = new TreeMap<>();
        request.put("systemInstruction", createSystemInstruction(sLang, tLang));
        request.put("contents", createContents(text));
        request.put("generationConfig", createGenerationConfig());

        return MAPPER.writeValueAsString(request);
    }

    protected String extractTranslation(String json) throws MachineTranslateError {
        try {
            JsonNode root = MAPPER.readTree(json);

            JsonNode error = root.get("error");
            if (error != null && !error.isNull()) {
                String message = error.path("message").asText("");
                if (message.isEmpty()) {
                    message = error.toString();
                }
                throw new MachineTranslateError(message);
            }

            JsonNode candidates = root.get("candidates");
            if (candidates != null && candidates.isArray() && !candidates.isEmpty()) {
                JsonNode firstCandidate = candidates.get(0);
                JsonNode contentNode = firstCandidate.get("content");
                if (contentNode != null) {
                    JsonNode parts = contentNode.get("parts");
                    if (parts != null && parts.isArray()) {
                        for (JsonNode part : parts) {
                            String content = part.path("text").asText("");
                            if (!content.isEmpty()) {
                                return content;
                            }
                        }
                    }
                }
            }

            JsonNode choices = root.get("choices");
            if (choices != null && choices.isArray() && !choices.isEmpty()) {
                JsonNode firstChoice = choices.get(0);
                JsonNode messageNode = firstChoice.get("message");
                if (messageNode != null) {
                    String content = messageNode.path("content").asText("");
                    if (!content.isEmpty()) {
                        return content;
                    }
                }

                String text = firstChoice.path("text").asText("");
                if (!text.isEmpty()) {
                    return text;
                }
            }
        } catch (MachineTranslateError e) {
            throw e;
        } catch (Exception e) {
            Log.logErrorRB(e, "MT_JSON_ERROR");
            throw new MachineTranslateError(BUNDLE.getString("MT_JSON_ERROR"));
        }

        throw new MachineTranslateError(BUNDLE.getString("MT_ENGINE_GEMMA_BAD_RESPONSE"));
    }

    private String getApiKey() {
        return getCredential(PROPERTY_API_KEY);
    }

    private String getModel() {
        String model = System.getProperty(PROPERTY_MODEL, Preferences.getPreferenceDefault(PROPERTY_MODEL, DEFAULT_MODEL));
        return model.isEmpty() ? DEFAULT_MODEL : model;
    }

    private String getBaseUrl() {
        String baseUrl = System.getProperty(PROPERTY_URL, Preferences.getPreferenceDefault(PROPERTY_URL, DEFAULT_URL));
        return baseUrl.isEmpty() ? DEFAULT_URL : baseUrl;
    }

    private String buildRequestUrl(String apiKey) {
        StringBuilder url = new StringBuilder();
        url.append(getBaseUrl());

        if (!url.toString().endsWith("/")) {
            url.append('/');
        }

        url.append("models/").append(getModel()).append(GENERATE_CONTENT_SUFFIX);

        if (!apiKey.isEmpty()) {
            url.append("?key=").append(URLEncoder.encode(apiKey, StandardCharsets.UTF_8));
        }

        return url.toString();
    }

    private String fetchTranslation(String requestUrl, String request, String sourceText)
            throws Exception {
        String response;
        try {
            response = HttpConnectionUtils.postJSON(requestUrl, request, new TreeMap<>());
        } catch (HttpConnectionUtils.ResponseError e) {
            throw new MachineTranslateError(extractErrorMessage(e.body));
        }

        if (response == null) {
            return null;
        }

        String translated = extractTranslation(response);
        translated = unescapeHTML(translated);
        translated = cleanSpacesAroundTags(translated, sourceText);
        return translated;
    }

    private static Map<String, Object> createSystemInstruction(Language sLang, Language tLang) {
        Map<String, Object> instruction = new TreeMap<>();
        instruction.put("parts", List.of(part(buildSystemPrompt(sLang, tLang))));
        return instruction;
    }

    private static List<Map<String, Object>> createContents(String text) {
        List<Map<String, Object>> contents = new ArrayList<>();
        Map<String, Object> userMessage = new TreeMap<>();
        userMessage.put("role", "user");
        userMessage.put("parts", List.of(part(text)));
        contents.add(userMessage);
        return contents;
    }

    private static Map<String, Object> createGenerationConfig() {
        Map<String, Object> generationConfig = new TreeMap<>();
        generationConfig.put("temperature", 0.0d);
        return generationConfig;
    }

    private static Map<String, String> part(String text) {
        Map<String, String> part = new TreeMap<>();
        part.put("text", text);
        return part;
    }

    private static String buildSystemPrompt(Language sLang, Language tLang) {
        return "You are a professional translation engine for OmegaT. Translate from "
            + describeLanguage(sLang) + " to " + describeLanguage(tLang)
            + ". Preserve tags, placeholders, and line breaks. Return only the translated text.";
    }

    private static String describeLanguage(Language language) {
        String locale = language.getLocaleCode();
        if (locale != null && !locale.isEmpty()) {
            return locale.replace('_', '-');
        }
        return language.getLanguageCode();
    }

    private static String extractErrorMessage(String json) {
        try {
            JsonNode root = MAPPER.readTree(json);
            JsonNode error = root.get("error");
            if (error != null) {
                String message = error.path("message").asText("");
                if (!message.isEmpty()) {
                    return message;
                }
            }
        } catch (Exception e) {
            Log.log(e);
        }
        return BUNDLE.getString("MT_ENGINE_GEMMA_BAD_RESPONSE");
    }
}
