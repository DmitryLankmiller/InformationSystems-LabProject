package ru.ifmo.se.service;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@ApplicationScoped
public class ObjectStorageService {
    private S3Client client;
    private String bucket;

    @PostConstruct
    void initialize() {
        bucket = requiredEnv("S3_BUCKET");
        client = S3Client.builder()
            .endpointOverride(URI.create(requiredEnv("S3_ENDPOINT")))
            .region(Region.of(System.getenv().getOrDefault("S3_REGION", "us-east-1")))
            .credentialsProvider(StaticCredentialsProvider.create(
                AwsBasicCredentials.create(
                    requiredEnv("S3_ACCESS_KEY"),
                    requiredEnv("S3_SECRET_KEY"))))
            .forcePathStyle(true)
            .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(30)))
            .httpClientBuilder(UrlConnectionHttpClient.builder()
                .connectionTimeout(Duration.ofSeconds(5)))
            .build();
    }

    public void upload(String key, InputStream content, long contentLength, String contentType) {
        client.putObject(request -> request.bucket(bucket).key(key).contentType(contentType),
            RequestBody.fromInputStream(content, contentLength));
    }

    public InputStream download(String key) {
        return client.getObject(request -> request.bucket(bucket).key(key));
    }

    public void delete(String key) {
        client.deleteObject(request -> request.bucket(bucket).key(key));
    }

    @PreDestroy
    void close() {
        client.close();
    }

    private String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing environment variable " + name);
        }
        return value;
    }
}
