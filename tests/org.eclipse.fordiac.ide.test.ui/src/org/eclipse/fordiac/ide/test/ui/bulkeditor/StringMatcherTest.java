/*******************************************************************************
 * Copyright (c) 2026 Jenil Langaliya
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely AI-generated.
 * The AI-generated portions are made available under CC0-1.0.
 * Assisted-by: OpenAI Codex (GPT-6)
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.ui.bulkeditor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.fordiac.ide.bulkeditor.search.MatcherConfig;
import org.eclipse.fordiac.ide.bulkeditor.search.StringMatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@SuppressWarnings("nls")
class StringMatcherTest {

	@ParameterizedTest
	@CsvSource({ "\\D+, Motor, 123", "\\d+, 123, Motor", "\\W+, ---, Motor", "\\w+, Motor, ---", "\\S+, Motor, ' '",
			"\\s+, ' ', Motor" })
	void caseInsensitiveRegexPreservesCharacterClasses(final String regex, final String accepted,
			final String rejected) {
		final var config = new MatcherConfig(true, regex, false, false, false, true);
		assertTrue(matches(accepted, config));
		assertFalse(matches(rejected, config));
	}

	@Test
	void entireRegexMatchesOnlyCompleteAlternatives() {
		final var config = new MatcherConfig(true, "START|STOP", true, false, true, true);
		assertTrue(matches("START", config));
		assertTrue(matches("STOP", config));
		assertFalse(matches("START_AUX", config));
		assertFalse(matches("PRE_STOP", config));
		assertFalse(matches("start", config));
	}

	@Test
	void entireRegexRejectsAnUnmatchedFinalLineTerminator() {
		final var config = new MatcherConfig(true, "START", true, false, true, true);
		assertFalse(matches("START\n", config));
	}

	@Test
	void partialRegexFindsEitherAlternativeWithinTheField() {
		final var config = new MatcherConfig(true, "START|STOP", true, false, false, true);
		assertTrue(matches("START_AUX", config));
		assertTrue(matches("PRE_STOP", config));
	}

	@Test
	void inlineCaseOverrideSeesTheOriginalInput() {
		final var config = new MatcherConfig(true, "(?-i:\\x{41})", false, false, false, true);
		assertTrue(matches("A", config));
		assertFalse(matches("a", config));
	}

	@ParameterizedTest
	@CsvSource({ "ä, Ä", "Ä, ä" })
	void caseInsensitiveRegexMatchesUnicodeLetters(final String regex, final String field) {
		final var config = new MatcherConfig(true, regex, false, false, false, true);
		assertTrue(matches(field, config));
	}

	@Test
	void caseInsensitiveWordClassRequiresExplicitUnicodeCharacterClasses() {
		final var defaultClasses = new MatcherConfig(true, "\\w+", false, false, false, true);
		assertFalse(matches("ä", defaultClasses));
		final var unicodeClasses = new MatcherConfig(true, "(?U)\\w+", false, false, false, true);
		assertTrue(matches("ä", unicodeClasses));
	}

	@Test
	void literalSearchKeepsSubstringAndExactMatching() {
		final var substring = new MatcherConfig(true, "motor", false, false, false, false);
		assertTrue(matches("MainMOTOR", substring));
		final var exact = new MatcherConfig(true, "motor", false, false, true, false);
		assertTrue(matches("MOTOR", exact));
		assertFalse(matches("MainMOTOR", exact));
	}

	@Test
	void invalidRegexFallsBackToCaseInsensitiveLiteralMatching() {
		final var config = new MatcherConfig(true, "[a", false, false, false, true);
		assertNull(StringMatcher.createPattern(config));
		assertTrue(matches("x[A", config));
		assertFalse(matches("xA", config));
	}

	@Test
	void entireRegexFallsBackToLiteralLoneBackslash() {
		final var config = new MatcherConfig(true, "\\", false, false, true, true);
		assertNull(StringMatcher.createPattern(config));
		assertTrue(matches("\\", config));
		assertFalse(matches("$", config));
		assertFalse(matches("x\\", config));
	}

	@Test
	void activeFilterRejectsNullAndInactiveFilterAcceptsIt() {
		final var missingQuery = new MatcherConfig(true, null, false, false, false, true);
		assertNull(StringMatcher.createPattern(missingQuery));
		assertFalse(matches("Motor", missingQuery));
		final var regex = new MatcherConfig(true, ".", false, false, false, true);
		assertFalse(matches(null, regex));
		assertTrue(matches(null, MatcherConfig.INACTIVE));
	}

	private static boolean matches(final String field, final MatcherConfig config) {
		return StringMatcher.matches(field, config, StringMatcher.createPattern(config));
	}
}
