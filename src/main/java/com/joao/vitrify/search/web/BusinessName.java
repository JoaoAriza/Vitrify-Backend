package com.joao.vitrify.search.web;

import com.joao.vitrify.shared.i18n.PlainText;
import com.joao.vitrify.shared.i18n.SupportedLocales;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Compara o nome do negócio com um endereço de site, um @ ou um título. "Save H2O Mobile Car Dry
 * Cleaning" é save-h2o.com porque o endereço se parte inteiro em palavras do nome — e
 * dublincarwash.ie não é dele, porque só tem palavras que servem para qualquer lava-rápido.
 *
 * <p>Por isso as palavras do nome se dividem em duas: as que identificam ("save", "h2o") e as que
 * não provam nada (ramo, cidade, artigo, forma jurídica: search/generic-words.txt). Puro, sem rede.
 */
final class BusinessName {

    /** Quanto do nome está no endereço, do mais forte para o mais fraco. */
    enum Match {
        /** O nome inteiro ou duas ou mais palavras que identificam: difícil ser de outro. */
        STRONG,
        /** A única palavra que identifica: pode ser de um xará. */
        SINGLE,
        /** O nome só tem palavras comuns e o endereço é ele inteiro: "Car Wash Dublin". */
        GENERIC,
        /** Só algumas das palavras que identificam. */
        PARTIAL,
        NONE
    }

    /** "Elite Shine | Best valeting in Dublin": o nome é o que vem antes do separador. */
    private static final Pattern SEPARATOR = Pattern.compile("\\s+[-–—/·•:@]\\s+|\\s*[|(•·,–—]\\s*|:\\s+");
    /** Como o "&" é escrito num endereço, quando é. */
    private static final Set<String> AND = Set.of("and", "e", "y", "et", "und", "i", "n");
    /** Letras finais que fazem o plural com "-es": contador → contadores, local → locales, jardin → jardines. */
    private static final String PLURAL_ES = "rln";
    private static final int MAX_WORDS = 30;
    private static final int MAX_ADDRESS = 80;

    private static final Set<String> GENERIC = new HashSet<>();
    /** Artigos, preposições e formas jurídicas: o endereço costuma pular. */
    private static final Set<String> DROPPABLE = new HashSet<>();
    /** As do bloco "Formas jurídicas" que não são também palavra de nome ("company", "sa", "ev"…). */
    private static final Set<String> LEGAL_FORMS = Set.of("ltd", "limited", "llc", "inc", "plc", "gmbh", "sarl", "srl",
            "srls", "snc", "lda", "unipessoal", "ltda", "mei", "eireli", "epp", "sp", "zoo", "pty");
    /** "Lane", "rua": o nome da rua precisa dela, mas ela sozinha é de qualquer um. */
    private static final Set<String> STREET = new HashSet<>();

    static {
        WordList.lines("search/street-words.txt").forEach(line -> STREET.addAll(List.of(line.split("\s+"))));
        for (String line : WordList.lines("search/generic-words.txt")) {
            boolean droppable = line.startsWith("- ");
            List<String> words = List.of((droppable ? line.substring(2) : line).split("\\s+"));
            GENERIC.addAll(words);
            if (droppable) {
                DROPPABLE.addAll(words);
            }
        }
    }

    /**
     * Uma palavra do nome. "Müller" tem duas formas: muller e mueller.
     *
     * @param own      não é palavra comum: faz parte do que se procura
     * @param street   own, mas é só a palavra de rua: não identifica ninguém
     * @param required tem de estar no endereço para ele ter o nome inteiro
     */
    private record Word(Set<String> forms, boolean own, boolean street, boolean required) {

        boolean identifies() {
            return own && !street;
        }
    }

    private final String main;
    private final List<Word> words;
    private final String phrase;
    /** Podem sobrar no endereço sem provar nem desmentir: ramo, cidade, país, o resto do nome. */
    private final Set<String> fillers;
    private final long own;
    private final long identifying;
    private final long required;

    private BusinessName(String main, List<Word> words, Set<String> fillers) {
        this.main = main;
        this.words = words;
        this.phrase = String.join(" ", plain(main));
        this.fillers = fillers;
        this.own = mask(words, Word::own);
        this.identifying = mask(words, Word::identifies);
        this.required = mask(words, Word::required);
    }

    /**
     * @param category o ramo, como foi digitado na busca ou no cadastro
     * @param places   cidade e estado
     */
    static BusinessName of(String name, String category, Collection<String> places, String countryCode) {
        Set<String> placeWords = new HashSet<>();
        places.forEach(place -> split(place).forEach(placeWords::addAll));
        countryWords(countryCode).forEach(placeWords::add);
        Set<String> common = new HashSet<>(GENERIC);
        split(category).forEach(common::addAll);
        common.addAll(placeWords);

        String main = mainPart(name, common);
        List<Word> words = wordsOf(main).stream().limit(MAX_WORDS)
                .map(forms -> {
                    boolean own = forms.stream().noneMatch(f -> f.length() < 2 || common.contains(f)
                            || f.chars().allMatch(Character::isDigit));
                    boolean required = forms != AND
                            && forms.stream().noneMatch(f -> DROPPABLE.contains(f) || placeWords.contains(f));
                    return new Word(forms, own, own && forms.stream().anyMatch(STREET::contains), required);
                })
                .toList();
        Set<String> fillers = new HashSet<>();
        Stream.concat(common.stream(), split(name).stream().flatMap(Set::stream))
                .filter(w -> w.length() >= 2).forEach(fillers::add);
        return new BusinessName(main, words, fillers);
    }

    private static String mainPart(String name, Set<String> common) {
        for (String part : SEPARATOR.split(name.trim())) {
            boolean identifies = split(part).stream()
                    .anyMatch(forms -> forms.stream().noneMatch(f -> f.length() < 2 || common.contains(f)));
            if (identifies) {
                return part.trim();
            }
        }
        return name.trim();
    }

    /** O nome sem o slogan: é o que vai na pergunta para a busca. */
    String main() {
        return main;
    }

    /** Duas palavras que identificam: difícil haver outro com o mesmo nome. */
    boolean isDistinctive() {
        return Long.bitCount(identifying) >= 2;
    }

    /** "ltd", "lda": ninguém põe no endereço. */
    static boolean isLegalForm(String word) {
        return LEGAL_FORMS.contains(word);
    }

    /** Artigo, preposição ou forma jurídica: o endereço costuma pular. */
    static boolean isDroppable(String word) {
        return DROPPABLE.contains(word);
    }

    /**
     * @param compact o endereço só com letras e números: "save-h2o" → "saveh2o"
     */
    Match match(String compact) {
        if (compact.isEmpty() || compact.length() > MAX_ADDRESS || words.isEmpty()) {
            return Match.NONE;
        }
        Match best = Match.NONE;
        for (long covered : coverings(compact)) {
            Match match = strength(covered);
            if (match.compareTo(best) < 0) {
                best = match;
            }
        }
        return best;
    }

    private Match strength(long covered) {
        int total = Long.bitCount(identifying);
        boolean whole = Long.bitCount(required) >= 2 && (covered & required) == required;
        if (total == 0) {
            return whole ? Match.GENERIC : Match.NONE;
        }
        if ((covered & identifying) == 0) {
            return Match.NONE;
        }
        if ((covered & own) != own) {
            return Match.PARTIAL;
        }
        return total >= 2 || whole ? Match.STRONG : Match.SINGLE;
    }

    /**
     * Todos os jeitos de partir o endereço inteiro em palavras do nome e palavras comuns; de cada um,
     * quais palavras do nome entraram (um bit por palavra). Sobrou uma letra = não é deste nome.
     */
    private Set<Long> coverings(String compact) {
        List<Set<Long>> reached = new ArrayList<>();
        for (int i = 0; i <= compact.length(); i++) {
            reached.add(new LinkedHashSet<>());
        }
        reached.getFirst().add(0L);
        for (int at = 0; at < compact.length(); at++) {
            Set<Long> here = reached.get(at);
            if (here.isEmpty()) {
                continue;
            }
            for (int w = 0; w < words.size(); w++) {
                for (String form : words.get(w).forms()) {
                    if (compact.startsWith(form, at)) {
                        Set<Long> next = reached.get(at + form.length());
                        for (long covered : here) {
                            next.add(covered | 1L << w);
                        }
                    }
                }
            }
            for (String filler : fillers) {
                if (compact.startsWith(filler, at)) {
                    reached.get(at + filler.length()).addAll(here);
                }
            }
        }
        return reached.getLast();
    }

    /**
     * O título tem o nome: as palavras que identificam, juntas e na ordem ("Waterless Cleaning | Save H2O",
     * mas não "Save our H2O"); se não há nenhuma, o nome inteiro.
     */
    boolean isIn(String title) {
        if (identifying == 0) {
            return words.size() >= 2 && (" " + String.join(" ", plain(title)) + " ").contains(" " + phrase + " ");
        }
        List<Set<String>> sought = words.stream().filter(Word::own).map(Word::forms).toList();
        List<Set<String>> there = split(title).stream().filter(forms -> forms.stream().noneMatch(DROPPABLE::contains))
                .toList();
        for (int at = 0; at + sought.size() <= there.size(); at++) {
            int matched = 0;
            while (matched < sought.size() && !Collections.disjoint(sought.get(matched), there.get(at + matched))) {
                matched++;
            }
            if (matched == sought.size()) {
                return true;
            }
        }
        return false;
    }

    // ── Palavras ──────────────────────────────────────────────────────────────

    /**
     * As palavras do nome como aparecem num endereço: "Sabor & Cia" é saborecia.com.br, "Tantech
     * Electricals" é tantechelectrical.co.uk e "Reparação Esquentador Braga" é
     * reparacaoesquentadoresbraga.pt (o plural em "-es" do português e do espanhol).
     */
    private static List<Set<String>> wordsOf(String name) {
        List<Set<String>> words = new ArrayList<>();
        for (String part : name.split("[&+]")) {
            if (!words.isEmpty()) {
                words.add(AND);
            }
            for (Set<String> forms : split(part)) {
                Set<String> all = new LinkedHashSet<>(forms);
                for (String form : forms) {
                    if (form.length() > 4 && form.endsWith("s")) {
                        all.add(form.substring(0, form.length() - 1));
                    } else if (form.length() >= 4) {
                        all.add(form + "s");
                    }
                    if (form.length() > 6 && form.endsWith("es") && PLURAL_ES.indexOf(form.charAt(form.length() - 3)) >= 0) {
                        all.add(form.substring(0, form.length() - 2));
                    } else if (form.length() >= 4 && PLURAL_ES.indexOf(form.charAt(form.length() - 1)) >= 0) {
                        all.add(form + "es");
                    }
                }
                words.add(all);
            }
        }
        return words;
    }

    /** As palavras, cada uma com as formas em que aparece num endereço. */
    private static List<Set<String>> split(String text) {
        if (text == null) {
            return List.of();
        }
        List<String> plain = plain(text);
        // Em endereço alemão "Müller" quase sempre é "mueller".
        List<String> german = plain(text.toLowerCase(Locale.ROOT)
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue"));
        List<Set<String>> words = new ArrayList<>();
        for (int i = 0; i < plain.size(); i++) {
            words.add(plain.size() == german.size() ? new LinkedHashSet<>(List.of(plain.get(i), german.get(i)).stream()
                    .distinct().toList()) : Set.of(plain.get(i)));
        }
        return words;
    }

    private static List<String> plain(String text) {
        return Stream.of(PlainText.slug(text, 400).split("-")).filter(w -> !w.isEmpty()).toList();
    }

    /** "Irlanda", "Ireland", "Irland", "ie"…: o nome do país nos idiomas do app e a sigla. */
    private static Set<String> countryWords(String countryCode) {
        Set<String> words = new HashSet<>();
        if (countryCode == null) {
            return words;
        }
        String code = countryCode.toLowerCase(Locale.ROOT);
        words.add(code);
        if (code.equals("gb")) {
            words.add("uk");
        }
        for (String tag : SupportedLocales.ALL) {
            split(Locale.of("", countryCode).getDisplayCountry(Locale.forLanguageTag(tag))).forEach(words::addAll);
        }
        return words;
    }

    private static long mask(List<Word> words, Predicate<Word> test) {
        long mask = 0;
        for (int i = 0; i < words.size(); i++) {
            if (test.test(words.get(i))) {
                mask |= 1L << i;
            }
        }
        return mask;
    }
}
