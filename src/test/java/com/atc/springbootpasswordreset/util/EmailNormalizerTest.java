package com.atc.springbootpasswordreset.util;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EmailNormalizerTest {

	@Test
	void trimsAndLowerCases() {
		assertEquals("ali@gmail.com", EmailNormalizer.normalize("  Ali@GMAIL.com \t"));
	}

	@Test
	void uppercaseIIsNotTurnedIntoDotlessIUnderTurkishLocale() {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("tr-TR"));
			assertEquals("ali@gmail.com", EmailNormalizer.normalize("ALI@GMAIL.COM"));
		} finally {
			Locale.setDefault(original);
		}
	}

	@Test
	void providerSpecificAliasesAreKept() {
		assertEquals("ali.veli+test@gmail.com", EmailNormalizer.normalize("Ali.Veli+Test@gmail.com"));
	}

	@Test
	void nullStaysNull() {
		assertNull(EmailNormalizer.normalize(null));
	}
}
