package kr.aod.mdm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication
public class Mdm {
    public static void main(String[] args) {
        SpringApplication.run(Mdm.class, args);
    }
}
