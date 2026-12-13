package com.thonbecker.bibleverse.functions;

import com.thonbecker.bibleverse.model.AboutResponse;
import java.time.Instant;
import java.util.function.Supplier;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;

@Component
public class AboutHandler implements Supplier<AboutResponse> {
    private final BuildProperties buildProperties;

    public AboutHandler(BuildProperties buildProperties) {
        this.buildProperties = buildProperties;
    }

    @Override
    public AboutResponse get() {
        Instant builtAt = buildProperties.getTime();
        return new AboutResponse(
                "healthy",
                buildProperties.getName(),
                buildProperties.getVersion(),
                builtAt == null ? null : builtAt.toString());
    }
}
