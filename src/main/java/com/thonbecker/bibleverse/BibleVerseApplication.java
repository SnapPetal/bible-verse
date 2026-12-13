package com.thonbecker.bibleverse;

import com.thonbecker.bibleverse.service.BibleVerseProperties;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.util.ObjectUtils;

@SpringBootApplication
@EnableConfigurationProperties(BibleVerseProperties.class)
public class BibleVerseApplication {
    private static final Logger log = LoggerFactory.getLogger(BibleVerseApplication.class);

    public static void main(String[] args) {
        log.info("==> Starting: BibleVerseApplication");
        if (!ObjectUtils.isEmpty(args)) {
            log.info("==>  args: {}", Arrays.asList(args));
        }
        SpringApplication.run(BibleVerseApplication.class, args);
    }
}
