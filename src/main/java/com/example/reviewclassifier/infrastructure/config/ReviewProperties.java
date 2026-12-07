package com.example.reviewclassifier.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

@ConfigurationProperties(prefix = "review")
public class ReviewProperties {
    private Model model = new Model();
    private Critical critical = new Critical();
    private Quality quality = new Quality();

    public Model getModel() { return model; }
    public void setModel(Model model) { this.model = model; }
    public Critical getCritical() { return critical; }
    public void setCritical(Critical critical) { this.critical = critical; }
    public Quality getQuality() { return quality; }
    public void setQuality(Quality quality) { this.quality = quality; }

    public static class Model {
        private String type = "demo";
        private String path = "./models/sentiment_v1.bin";
        private String version = "sentiment_v1";
        private double positiveThreshold = 0.0;
        private Map<String, Double> demoWeights = new LinkedHashMap<>();

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public String getVersion() { return version; }
        public void setVersion(String version) { this.version = version; }
        public double getPositiveThreshold() { return positiveThreshold; }
        public void setPositiveThreshold(double positiveThreshold) { this.positiveThreshold = positiveThreshold; }
        public Map<String, Double> getDemoWeights() { return demoWeights; }
        public void setDemoWeights(Map<String, Double> demoWeights) { this.demoWeights = demoWeights; }
    }

    public static class Critical {
        private int maxRating = 2;
        public int getMaxRating() { return maxRating; }
        public void setMaxRating(int maxRating) { this.maxRating = maxRating; }
    }

    public static class Quality {
        private String serviceUrl = "";
        private long dispatchIntervalMs = 2000;
        private int batchSize = 20;
        private int maxAttempts = 10;
        private int slaMinutes = 15;
        private long requestTimeoutMs = 3000;

        public String getServiceUrl() { return serviceUrl; }
        public void setServiceUrl(String serviceUrl) { this.serviceUrl = serviceUrl; }
        public long getDispatchIntervalMs() { return dispatchIntervalMs; }
        public void setDispatchIntervalMs(long dispatchIntervalMs) { this.dispatchIntervalMs = dispatchIntervalMs; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
        public int getSlaMinutes() { return slaMinutes; }
        public void setSlaMinutes(int slaMinutes) { this.slaMinutes = slaMinutes; }
        public long getRequestTimeoutMs() { return requestTimeoutMs; }
        public void setRequestTimeoutMs(long requestTimeoutMs) { this.requestTimeoutMs = requestTimeoutMs; }
    }
}
