package com.thonbecker.bibleverse.service;

import java.io.InputStream;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;

@Service
@ConditionalOnRandomVerse
public class FileService implements AutoCloseable, DisposableBean {
    private final String bucketName;
    private S3Client s3Client;

    public FileService(BibleVerseProperties properties) {
        this.bucketName = properties.bucketName();
        this.s3Client = S3Client.builder()
                .region(Region.of(properties.region()))
                .httpClient(UrlConnectionHttpClient.create())
                .build();
    }

    public InputStream getFile(String fileName) {
        if (this.s3Client == null) {
            throw new IllegalStateException("FileService has already been closed");
        }
        GetObjectRequest objectRequest =
                GetObjectRequest.builder().key(fileName).bucket(bucketName).build();
        try {
            return this.s3Client.getObject(objectRequest);
        } catch (SdkException e) {
            throw new IllegalStateException("Failed to load S3 object: " + fileName, e);
        }
    }

    @Override
    public void close() {
        if (this.s3Client != null) {
            this.s3Client.close();
            this.s3Client = null;
        }
    }

    @Override
    public void destroy() {
        close();
    }
}
