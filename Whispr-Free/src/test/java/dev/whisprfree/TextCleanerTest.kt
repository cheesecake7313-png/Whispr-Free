package dev.whisprfree

import org.junit.Assert.assertEquals
import org.junit.Test

class TextCleanerTest {
    @Test fun punctuationAndFillers() = assertEquals("hello, I am here.", TextCleaner.clean("um hello comma i i am here period"))
    @Test fun backtrack() = assertEquals("at five", TextCleaner.clean("at four scratch that at five"))
    @Test fun snippet() = assertEquals("a@b.com", TextCleaner.clean("my email", snippets = "my email=a@b.com"))
    @Test fun cursor() = assertEquals(" Next", TextCleaner.fit("next", "Done."))
    @Test fun dictionary() = assertEquals("use Kotlin", TextCleaner.clean("use cot lin", "cot lin=Kotlin"))
    @Test fun lines() = assertEquals("one\nTwo", TextCleaner.clean("one new line two"))

    @Test fun literalEscapesACommand() = assertEquals("the trial period ends.", TextCleaner.clean("the trial literal period ends period"))
    @Test fun consecutiveCommands() = assertEquals("hi,\n\nThere", TextCleaner.clean("hi comma new paragraph there"))
    @Test fun quotesAndBrackets() = assertEquals("say \"hi\" (now);", TextCleaner.clean("say open quote hi close quote open parenthesis now close parenthesis semicolon"))
    @Test fun wordsContainingCommandsAreLeftAlone() = assertEquals("periodic commas", TextCleaner.clean("periodic commas"))
    @Test fun fillersDoNotBreakHyphenatedWords() = assertEquals("uh-huh the end", TextCleaner.clean("uh-huh the um the end [unk]"))
    @Test fun blankDictionaryKeyIsIgnored() = assertEquals("hello", TextCleaner.clean("hello", "  =x"))
    @Test fun longestDictionaryEntryWins() = assertEquals("NYC", TextCleaner.clean("new york city", "new york=NY\nnew york city=NYC"))
    @Test fun dictionaryWithSymbols() = assertEquals("I use C++", TextCleaner.clean("i use c++", "c++=C++"))
    @Test fun leadingScratch() {
        assertEquals("at five", TextCleaner.afterLeadingScratch("scratch that at five"))
        assertEquals("", TextCleaner.afterLeadingScratch("Scratch that"))
        assertEquals(null, TextCleaner.afterLeadingScratch("at four scratch that at five"))
        assertEquals(null, TextCleaner.afterLeadingScratch("scratch thatch"))
    }
    @Test fun keepsMixedCaseAtSentenceStart() = assertEquals("iPhone", TextCleaner.fit("iPhone", ""))
    @Test fun midSentenceAfterSpace() = assertEquals("next", TextCleaner.fit("next", "and "))
    @Test fun capitalAfterClosingQuote() = assertEquals(" Then", TextCleaner.fit("then", "He said \"go.\""))
    @Test fun noSpaceAfterOpeners() {
        assertEquals("word", TextCleaner.fit("word", "("))
        assertEquals("word", TextCleaner.fit("word", "say \""))
        assertEquals("\"", TextCleaner.fit("\"", "say \"hi"))
    }
    @Test fun trailingSpaceBeforeAWord() = assertEquals(" big ", TextCleaner.fit("big", "a", "dog"))
}
