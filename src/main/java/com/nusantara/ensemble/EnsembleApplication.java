package com.nusantara.ensemble;

import com.nusantara.ensemble.arrange.Benchmark;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.io.IOException;
import java.util.Arrays;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class EnsembleApplication {
    public static void main(String[] args) throws IOException {
        if (args.length > 0 && args[0].equals("benchmark")) {
            Benchmark.main(Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        SpringApplication.run(EnsembleApplication.class, args);
    }
}
