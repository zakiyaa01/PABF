package com.unand.asrama;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = {
        "app.jwt.secret=test-only-jwt-signing-key-for-automated-tests-min-32-bytes"
})
class AsramaBackendApplicationTests {

	@Test
	void contextLoads() {
	}

}
