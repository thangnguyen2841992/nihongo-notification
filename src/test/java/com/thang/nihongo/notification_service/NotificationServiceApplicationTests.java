package com.thang.nihongo.notification_service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.config.import=", "spring.datasource.url=jdbc:h2:mem:notification_startup;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "security.jwt.mode=rsa", "security.jwt.validate-claims=true", "security.jwt.allow-legacy-hmac=false",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "eureka.client.enabled=false", "spring.cloud.discovery.enabled=false",
        "spring.kafka.listener.auto-startup=false", "spring.kafka.admin.auto-create=false", "wallet.mail.enabled=false",
        "spring.mail.host=127.0.0.1", "spring.mail.username=test@example.test", "spring.mail.password=test"
})
class NotificationServiceApplicationTests {

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    org.springframework.mail.javamail.JavaMailSender sender;

	@Test
	void contextLoads() {
	}

}
