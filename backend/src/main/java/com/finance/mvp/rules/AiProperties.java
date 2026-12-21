package com.finance.mvp.rules;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    private boolean enabled = false;
    private boolean autoActivate = false;
    private String provider = "gemini";
    private String model = "gemini-3.5-flash-lite";
    private String apiKey = "";
    private String baseUrl = "";
    private int maxDailyCalls = 100;
    private int verifyFailureDisableThreshold = 2;
    private int timeoutSeconds = 60;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isAutoActivate() {
        return autoActivate;
    }

    public void setAutoActivate(boolean autoActivate) {
        this.autoActivate = autoActivate;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public int getMaxDailyCalls() {
        return maxDailyCalls;
    }

    public void setMaxDailyCalls(int maxDailyCalls) {
        this.maxDailyCalls = maxDailyCalls;
    }

    public int getVerifyFailureDisableThreshold() {
        return verifyFailureDisableThreshold;
    }

    public void setVerifyFailureDisableThreshold(int verifyFailureDisableThreshold) {
        this.verifyFailureDisableThreshold = verifyFailureDisableThreshold;
    }

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }
}
