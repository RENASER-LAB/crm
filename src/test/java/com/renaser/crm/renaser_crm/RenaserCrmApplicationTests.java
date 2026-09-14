package com.renaser.crm.renaser_crm;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** El contexto levanta con H2 y el mismo V1__schema.sql que corre en Postgres. */
@SpringBootTest
@ActiveProfiles("test")
class RenaserCrmApplicationTests {

	@Test
	void contextLoads() {
	}

}
