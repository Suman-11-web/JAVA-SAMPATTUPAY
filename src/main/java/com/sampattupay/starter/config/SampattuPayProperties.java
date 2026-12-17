package com.sampattupay.starter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "sampattupay")
public class SampattuPayProperties {

    private String apiKey = "pk_test_replace_with_your_gateway_key";
    private String webhookSecret = "";
    private String baseUrl = "https://payloom.pythonanywhere.com";
    private String sdkUrl = "https://payloom.pythonanywhere.com/payment.js";
    private long webhookToleranceSeconds = 300L;
    private String storeName = "SampattuPay Spring Boot Store";

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }

    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getSdkUrl() {
        return sdkUrl;
    }

    public void setSdkUrl(String sdkUrl) {
        this.sdkUrl = sdkUrl;
    }

    public long getWebhookToleranceSeconds() {
        return webhookToleranceSeconds;
    }

    public void setWebhookToleranceSeconds(long webhookToleranceSeconds) {
        this.webhookToleranceSeconds = webhookToleranceSeconds;
    }

    public String getStoreName() {
        return storeName;
    }

    public void setStoreName(String storeName) {
        this.storeName = storeName;
    }

    public boolean isLiveKeyConfigured() {
        return apiKey != null && !apiKey.isBlank() && !apiKey.contains("replace_with_your_gateway_key");
    }
}
