package com.zapla.tv;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sorts a cast video into the catalog from its page title and address alone: a series episode
 * (show, season, episode), a film (name, year) or something else. No network, no site lists.
 */
final class TitleParser {
    static final String SERIES = "series", FILM = "film", OTHER = "other";

    static final class Parsed {
        String kind = OTHER, show = "";
        int season, episode, year;

        @Override public String toString() { return kind + "|" + show + "|" + season + "|" + episode + "|" + year; }
    }

    private TitleParser() { }

    /**
     * Case-insensitive with Unicode word boundaries, so \\b sees ö, ç, ı, İ as letters.
     * Android's regex engine (ICU) is Unicode-aware already and rejects UNICODE_CHARACTER_CLASS
     * (IllegalArgumentException: the player crashed on every video); the desktop JVM of the unit tests needs it.
     */
    private static final int CI = ciFlags();

    private static Pattern compile(String re) { return Pattern.compile(re); }

    /**
     * Case-insensitive patterns also take the capital dotted İ for every i: Android's engine folds İ to
     * "i + combining dot", so "FİLMİ", "Ön İzleme" and "İncelemesi" did not match filmi, izleme, inceleme.
     */
    private static Pattern compile(String re, int flags) {
        return Pattern.compile((flags & Pattern.CASE_INSENSITIVE) != 0 ? dottedI(re) : re, flags);
    }

    /** Every literal i in a regex source becomes [iİ] (or iİ inside a character class). */
    static String dottedI(String re) {
        StringBuilder b = new StringBuilder(re.length() + 16);
        boolean inClass = false;
        for (int i = 0; i < re.length(); i++) {
            char c = re.charAt(i);
            if (c == '\\' && i + 1 < re.length()) {   // an escape: copy it whole, \p{...} included
                char n = re.charAt(i + 1);
                b.append(c).append(n);
                i++;
                if ((n == 'p' || n == 'P') && i + 1 < re.length() && re.charAt(i + 1) == '{') {
                    int end = re.indexOf('}', i);
                    if (end > 0) { b.append(re, i + 1, end + 1); i = end; }
                }
                continue;
            }
            if (c == '[' ) inClass = true;
            else if (c == ']') inClass = false;
            if (c == 'i') b.append(inClass ? "iİ" : "[iİ]");
            else b.append(c);
        }
        return b.toString();
    }

    private static int ciFlags() {
        int base = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        try {
            Pattern.compile("a", base | Pattern.UNICODE_CHARACTER_CLASS);
            return base | Pattern.UNICODE_CHARACTER_CLASS;
        } catch (IllegalArgumentException android) {
            return base;
        }
    }

    /** Season and episode in a title, most specific first. Group 1 = season, group 2 = episode. */
    private static final Pattern[] SEASON_EPISODE = {
            compile("\\bS(\\d{1,2})\\s*[._-]?\\s*E(\\d{1,3})\\b", CI),
            compile("\\bS(\\d{1,2})\\s*[._-]?\\s*(?:Ep\\.?\\s*|B)(\\d{1,4})\\b", CI),   // "S2 Ep12", Turkish "S2 B48" (sezon, bölüm)
            compile("\\b(\\d{1,2})\\s*\\.?\\s*Sezon\\s*[,:–-]?\\s*(\\d{1,4})\\s*\\.?\\s*B[öo]l[üu]m", CI),
            compile("\\bSezon\\s*(\\d{1,2})\\s*[,:–-]?\\s*B[öo]l[üu]m\\s*(\\d{1,4})", CI),
            compile("\\bSeason\\s*(\\d{1,2})\\s*[,:–-]?\\s*(?:Episode|Ep\\.?)\\s*(\\d{1,4})", CI),
            compile("(?<![\\d.])(\\d{1,2})x(\\d{1,3})\\b", CI),
    };
    /** Episode only (season 1). Group 1 = episode. */
    private static final Pattern[] EPISODE = {
            compile("\\b(\\d{1,4})\\s*[-–]\\s*\\d{1,4}\\s*\\.\\s*B[öo]l[üu]m", CI),   // 89-90. Bölüm: the first
            compile("\\b(\\d{1,4})\\s*\\.\\s*B[öo]l[üu]m", CI),
            compile("\\bB[öo]l[üu]m\\s*(\\d{1,4})\\b", CI),
            compile("\\b(?:Episode|Ep\\.?)\\s*(\\d{1,4})\\b", CI),
            compile("\\s[-–]\\s+E(\\d{1,3})\\b", CI),   // "Blue Eye Samurai - E03"
            compile("(?<=\\S\\s)E(0\\d{1,2})(?=\\s*(?:[-–—|:]|$))"),   // "Shōgun E05 – …": a leading zero (not "BMW E46", "E200")
    };
    /** The same in addresses: /dizi-adi-2-sezon-5-bolum, /show/season-2/episode-5, /show-s02e05. */
    private static final Pattern[] URL_SEASON_EPISODE = {
            compile("[?&](?:sezon|season|s)=(\\d{1,2})\\b.*?[?&](?:bolum|bölüm|episode|ep|e)=(\\d{1,4})\\b", CI),
            compile("[/-](\\d{1,2})-sezon-(\\d{1,4})-bolum", CI),
            compile("sezon-(\\d{1,2})-bolum-(\\d{1,4})", CI),
            compile("sezon-(\\d{1,2})/bolum-(\\d{1,4})", CI),
            compile("season[-/](\\d{1,2})[/-]episode[-/](\\d{1,4})", CI),   // season-2/episode-5, /season/4/episode/8
            compile("-s(\\d{1,2})e(\\d{1,3})\\b", CI),
    };
    private static final Pattern URL_EPISODE = compile("[/-](\\d{1,4})-bolum\\b", CI);
    private static final Pattern YEAR = compile("(?<!\\d)(19\\d\\d|20[0-9]\\d)(?![\\d])");
    /** A "year" after next year is part of a name: Blade Runner 2049. */
    private static final int LAST_YEAR = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 2;
    /** Channel and service names that sites put next to the title. */
    private static final java.util.Set<String> CHANNELS = new java.util.HashSet<>(java.util.Arrays.asList(
            "trtizle", "trt1", "trt", "tabii", "startv", "star", "showtv", "show", "kanald", "atv", "fox", "now", "nowtv", "tv8",
            "tv8bucuk", "kanal7", "beyaztv", "teve2", "tv100", "haberturk", "cnnturk", "ntv", "netflix", "disney", "disneyplus",
            "primevideo", "amazonprimevideo", "prime", "blutv", "hbomax", "max", "exxen", "gain", "puhutv", "todtv", "tod", "youtube",
            "appletv", "hulu", "cartoonnetwork", "cartoonnetworkturkiye", "trtcocuk", "minikacocuk", "minikago", "bbc", "bbciplayer", "fx", "hbo", "paramount", "mubi", "dizibox", "dizilla"));
    /** Season named anywhere in the title: "2. Sezon Finali", "(4. Sezon)", "2nd Season", "Season 3". */
    private static final Pattern ANY_SEASON = compile(
            "\\b(\\d{1,2})\\s*\\.?\\s*sezon\\b(?:\\s*final[ıi]?)?|\\bsezon\\s*(\\d{1,2})\\b|\\b(\\d{1,2})(?:st|nd|rd|th)\\s+season\\b|\\bseason\\s*(\\d{1,2})\\b", CI);
    /** A whole season: The.Boys.S04.COMPLETE, Dark Season 2 Complete. */
    private static final Pattern SEASON_PACK = compile("\\bS(\\d{1,2})\\b(?!\\s*[._-]?\\s*E\\d)|\\bseason\\s*(\\d{1,2})\\s+(?:complete|full)\\b", CI);
    /** Videos about an episode, not the episode: reactions, explainers, reviews. */
    private static final Pattern ABOUT = compile(
            "\\b(reaction|react[ıi]on|tepki\\w*|explained|ending\\s*explained|a[çc][ıi]kland[ıi]|inceleme\\w*|review|recap|breakdown|"
                    + "theory|teori\\w*|analiz\\w*|behind\\s*the\\s*scenes|kamera\\s*arkas[ıi]|bloopers?|kesilen\\s*sahneler|[öo]zet\\w*|podcast\\w*)\\b", CI);   // a podcast's "Bölüm 210" is not a series
    /** A year that dates an event, not a film: "12 Aralık 2025", "21.12.2026", "2024/25". */
    private static final Pattern DATED_YEAR = compile(
            "(\\b(ocak|şubat|mart|nisan|mayıs|haziran|temmuz|ağustos|eylül|ekim|kasım|aralık|january|february|march|april|may|june|july|"
                    + "august|september|october|november|december)\\s+|\\d{1,2}[./]\\d{1,2}[./])(19|20)\\d\\d\\b|(19|20)\\d\\d/\\d{2}\\b", CI);
    /** Words of news, sport, music and live events: their year is not a film's. */
    private static final Pattern EVENT_WORD = compile(
            "\\b(haber\\w*|bülten\\w*|özet\\w*|highlights?|maç\\w*|konser\\w*|concert|canlı|live|gp|grand\\s*prix|euro|eurovision|grand\\s*final|full\\s*show|tören\\w*|ceremony|gala|"
                    + "dünya\\s*kupası|world\\s*cup|lig\\w*|league|podcast|röportaj|interview|festival\\w*|ödül\\w*|awards?)\\b", CI);
    /** Anime release: "[Group] Name - 47 (1080p) [ABCD].mkv" → Name, episode 47. */
    private static final Pattern DASH_EPISODE = compile("^(.+?)\\s+-\\s+(\\d{1,4})(?:v\\d)?$");
    /** A live stream, even one numbered like an episode: "Minecraft Survival Bölüm 5 Canlı Yayın". */
    private static final Pattern LIVE = compile("\\b(canl[ıi]\\s+yay[ıi]n\\w*|live\\s*stream\\w*)\\b", CI);
    private static final Pattern VIDEO_EXT = compile("\\.(mkv|mp4|m4v|avi|webm|mov|ts|m3u8|flv|wmv)$", CI);
    private static final Pattern RESOLUTION = compile("\\b(2160p|1080p|720p|480p|4k|uhd)\\b", CI);
    /** A film section in the address: /film/, /filmler/, /movies/. */
    private static final Pattern URL_FILM = compile("/(film|filmler|filmi|movie|movies|sinema)(/|-|$)", CI);
    /** Music videos: their year is a song's. */
    private static final Pattern MUSIC = compile("\\b(official\\s*(music\\s*)?(video|audio)|music\\s*video|lyric\\s*video|lyrics|video\\s*klip|klip|canlı\\s*performans)\\b", CI);
    /** A whole season outside file names: "Dark Season 2 Complete", "Masum 1. Sezon Tüm Bölümler". */
    private static final Pattern SEASON_PACK_WORDS = compile(
            "(?:\\bseason\\s*(\\d{1,2})|\\b(\\d{1,2})\\s*\\.?\\s*sezon)\\s+(?:complete|full|t[üu]m\\s*b[öo]l[üu]mler|b[üu]t[üu]n\\s*b[öo]l[üu]mler|tamam[ıi])\\b", CI);
    /** "Çizgi film" is a cartoon, not a film. */
    private static final Pattern FILM_WORD = compile("(?<![çc]izgi\\s)(?<![çc]izgi-)\\b(film|filmi|movie)\\b", CI);
    /** Words sites add around the name: "izle", "Full HD", "Türkçe Dublaj", "1080p"... */
    private static final Pattern NOISE = compile(
            "\\b(full\\s*hd|hd|4k|1080p|720p|480p|[iİI]zle|[iİ]ZLE|online|türkçe\\s*dublaj|turkce\\s*dublaj|dublaj|altyaz[ıi]l[ıi]|"
                    + "tr\\s*altyaz[ıi]|watch|free|stream(ing)?|tek\\s*parça|yerli\\s*dizi|yabanc[ıi]\\s*dizi|dizi|film|filmi|movie|"
                    + "son\\s*b[öo]l[üu]m|yeni\\s*b[öo]l[üu]m|full\\s*movie|sezon\\s*final[ıi]|[çc]izgi\\s*film|final\\s*b[öo]l[üu]m[üu]?|türkçe|turkce|full)\\b", CI);
    /** The same without the film words: for names like "The Super Mario Bros. Movie (2023)". */
    private static final Pattern NOISE_KEEP_FILM = compile(
            "\\b(full\\s*hd|hd|4k|1080p|720p|480p|[iİI]zle|online|türkçe\\s*dublaj|turkce\\s*dublaj|dublaj|altyaz[ıi]l[ıi]|"
                    + "tr\\s*altyaz[ıi]|tek\\s*parça|film|filmi|full\\s*movie|türkçe|turkce|full)\\b", CI);
    /** A trailer or teaser names an episode it is not: keep it out of the episode list. */
    private static final Pattern TRAILER = compile("\\b(fragman[ıi]?|trailer|teaser|tan[ıi]t[ıi]m|[öo]n\\s*izleme|[öo]nizleme|preview|sneak\\s*peek)\\b", CI);
    /** A season in the address, for titles that give only the episode: /dizi/teskilat/sezon-5/bolum-120. */
    private static final Pattern URL_SEASON = compile("(?:sezon|season)[-_/](\\d{1,2})\\b|[/-](\\d{1,2})-sezon\\b", CI);
    /** A file name as the title: Breaking.Bad.S05E14.1080p.mkv. */
    private static final Pattern FILE_NAME = compile("^[^\\s]+\\.(mkv|mp4|m4v|avi|webm|mov|ts|m3u8|flv|wmv)$|^[^\\s]*[._][^\\s]*[._][^\\s]*$", CI);
    private static final Pattern RELEASE_TAGS = compile(
            "\\b(web[- ]?dl|web[- ]?rip|blu[- ]?ray|brrip|bdrip|hdrip|dvdrip|hdtv|[xh] ?26[45]|hevc|aac|ac3|ddp?5 ?1|10bit|proper|repack|multi|nf|amzn|dsnp|complete)\\b", CI);
    private static final Pattern SEPARATORS = compile("\\s+[|–—-]\\s+|\\s*\\|\\s*|\\s+::\\s+");

    static Parsed parse(String title, String page) {
        Parsed p = parse0(title, page);
        p.show = casing(p.show, title);
        return p;
    }

    /** "the boys" → "The Boys", "YABANİ" → "Yabani"; mixed case is the site's own spelling and stays. */
    /** Turkish letters (matched case-sensitively: with case folding İ would match a plain i) or Turkish words. */
    private static final Pattern TURKISH_LETTER = compile("[İŞĞÇÖÜışğçöü]");
    private static final Pattern TURKISH_WORD = compile("\\b(b[öo]l[üu]m|sezon|izle|dizi|film[i]?|dublaj|par[çc]a)\\b", CI);

    /** Dotted capitals anywhere in a name: G.O.R.A., S.W.A.T. */
    private static final Pattern ACRONYM = compile("(?:^|\\s)(?:\\p{Lu}\\.){2,}\\p{Lu}?\\.?(?:\\s|$)");

    /** Words that only say "this is the channel's page", e.g. "Kanal D canlı", "Show TV izle". */
    private static final Pattern GENERIC = compile("\\b(canl[ıi]|yay[ıi]n[ıi]?|izle|live|stream|ana\\s*sayfa|full|hd|tv|watch|player|oynat[ıi]c[ıi])\\b", CI);

    /** A title that names only the channel or the site: the address's slug says more. */
    private static boolean generic(String t, String host) {
        String n = norm(GENERIC.matcher(t).replaceAll(" "));
        return n.isEmpty() || CHANNELS.contains(n) || (!host.isEmpty() && n.equals(norm(host)));
    }

    private static String casing(String s, String title) {
        if (s == null || s.length() < 4 || !s.matches("(?s).*\\p{L}.*")) return s;
        String in = title == null ? s : title;
        boolean turkish = TURKISH_LETTER.matcher(in).find() || TURKISH_WORD.matcher(in).find();
        Locale loc = turkish ? Locale.forLanguageTag("tr") : Locale.ROOT;
        if (s.equals(s.toLowerCase(loc))) return capitalise(s, loc);
        if (ACRONYM.matcher(s).find()) return s;   // "G.O.R.A.", "S.W.A.T.": dotted capitals stay as written
        if (s.equals(s.toUpperCase(loc)) && s.replaceAll("[^\\p{L}]", "").length() >= 4) return capitalise(s.toLowerCase(loc), loc);
        return s;
    }

    private static final String[] ORDINALS = {"birinci", "ikinci", "üçüncü", "dördüncü", "beşinci", "altıncı", "yedinci", "sekizinci", "dokuzuncu", "onuncu"};
    private static final Pattern ORDINAL_SEASON = compile(
            "\\b(birinci|ikinci|üçüncü|ucuncu|dördüncü|dorduncu|beşinci|besinci|altıncı|altinci|yedinci|sekizinci|dokuzuncu|onuncu)\\s+sezon\\b", CI);
    private static final Pattern ROMAN_SEASON = compile("\\b(season|sezon)\\s+(i{1,3}|iv|v|vi{1,3}|ix|x)\\b", CI);
    private static final Pattern ROMAN_DASH = compile("^(.+?)\\s+(II|III|IV|V|VI)\\s+-\\s+(\\d{1,4})\\b");
    private static final Pattern PART_EPISODE = compile("\\bpart\\s+(\\d{1,2})(?=\\s*[-–:,]?\\s*(?:episode|ep\\.?|b[öo]l[üu]m)\\s*\\d)", CI);
    private static final Pattern S_COMMA_EP = compile("\\bS(\\d{1,2})\\s*,\\s*Ep?\\.?\\s*(\\d{1,3})\\b", CI);
    private static final Pattern HASH_EPISODE = compile("(\\S)\\s+#(\\d{1,3})(?=\\s*(?:[|–—-]|$))");
    /** IPTV lists put a language or country before the name: "TR | Kuruluş Osman", "EN| The Witcher", "TR: Yalı Çapkını". */
    private static final Pattern SERIES_PREFIX = compile("^\\s*(?:مسلسل|سریال|سريال)\\s+");
    /**
     * Other languages' season and episode words, said the way the patterns above read them ("Season 2 Episode 5",
     * "Episode 5"). Season and episode together first, then the episode alone. Spaces around: some scripts have no
     * word breaks ("오징어 게임 시즌2 3화", "第5話「…」").
     */
    private static final String SE = " Season $1 Episode $2 ", EP = " Episode $1 ", SN = " Season $1 ";
    /**
     * Other languages' season and episode words, said the way the patterns above read them. Compiled with the same
     * Unicode word and space classes as the app's other patterns, so the JVM tests read them as the TV's ICU does.
     * Spaces around: some scripts have no word breaks ("오징어 게임 시즌2 3화", "第5話「…」").
     */
    private static Pattern[] fp(String... r) {
        Pattern[] out = new Pattern[r.length];
        for (int i = 0; i < r.length; i++) out[i] = compile(r[i], CI);
        return out;
    }
    /** Season and episode together. */
    private static final Pattern[] FOREIGN_SE = fp(
            "\\b(?:Staffel|Temporada|Saison|Stagione|Seizoen|S[äa]song|Sezon)\\s*(\\d{1,2})\\s*[,:–-]?\\s*"
                    + "(?:Folge|[ÉE]pisode|Epis[óo]dio|Episodio|Cap[íi]tulo|Cap\\.|Puntata|Aflevering|Avsnitt)\\s*(\\d{1,4})\\b",
            "\\b(\\d{1,2})\\s*сезон\\s*[,:–-]?\\s*(\\d{1,4})\\s*сери[яи]",
            "сезон\\s*(\\d{1,2})\\s*[,:–-]?\\s*сери[яи]\\s*(\\d{1,4})",
            "الموسم\\s*(\\d{1,2})\\s*[,:–-]?\\s*الحلقة\\s*(\\d{1,4})",
            "시즌\\s*(\\d{1,2})\\s*(\\d{1,4})\\s*[화회]");
    /** The season alone, when a separator or other words stand before the episode ("Dark Staffel 2 | Folge 5", "第2期"). */
    private static final Pattern[] FOREIGN_SEASON = fp(
            "\\b(?:Staffel|Temporada|Saison|Stagione)\\s*(\\d{1,2})\\b", "시즌\\s*(\\d{1,2})", "第\\s*(\\d{1,2})\\s*[期季]");
    /**
     * The episode alone. Not when a year stands in brackets: that is a film's name ("It: Capítulo 2 (2019)", "Star
     * Wars, épisode 1 : La Menace fantôme (1999)").
     */
    private static final Pattern[] FOREIGN_EP = fp(
            "(?<!\\p{L})(?:Folge|Épisode|Epis[óo]dio|Cap[íi]tulo|Cap\\.|Puntata|Aflevering|Avsnitt)\\s*(\\d{1,4})\\b",
            "\\b(\\d{1,4})\\s*серия",   // singular only: "BMW 3 серии" is the 3 Series
            "(?:الحلقة|قسمت)\\s*(\\d{1,4})",
            "(?<![\\d시즌제])(\\d{1,4})\\s*[화회](?![가-힣])",   // not "제59회": the 59th (awards, festivals)
            "第\\s*(\\d{1,4})\\s*[話话集]");   // not 回: "第75回紅白" is the 75th
    /** Apple TV+: "S2:E5", written together ("Galaxy S24: E3" is a phone). */
    private static final Pattern APPLE_SE = compile("\\bS(\\d{1,2}):E(\\d{1,3})\\b");
    private static final Pattern FILE_EPISODE = compile("(?<=\\S\\s)E(\\d{2,3})\\b");
    private static final Pattern PELICULA = compile("\\bpel[íi]cula\\b", CI);
    private static final Pattern SPACES = compile("\\s{2,}");
    private static final Pattern BRACKET_YEAR = compile("[(\\[](?:19|20)\\d\\d[)\\]]");
    private static final String[] WORD_NUMBERS = {"one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty"};
    /**
     * An episode as a word with its title after a colon: "Chapter Five: The Flea…", "Episode One: 1:23:45". Without
     * the colon it is a film's ("It Chapter Two (2019)"); with digits too ("John Wick: Chapter 4").
     */
    private static final Pattern WORD_EPISODE = compile("\\b(chapter|episode)\\s+(one|two|three|four|five|six|seven|eight|nine|ten|"
            + "eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty)(?=\\s*:)", CI);
    private static final Pattern BANNER = compile("(?:yeni\\s+sezon|sezon\\s+final[ıi]|yeni\\s+b[öo]l[üu]m|final\\s+b[öo]l[üu]m[üu]|new\\s+season|new\\s+episode)!?", CI);
    private static final Pattern IPTV_PREFIX = compile("^(?:TR|EN|DE|FR|AR|US|UK|ES|IT|NL|RU|AZ|GR)\\s*[|:]\\s*");
    private static final Pattern FILM_CUE = compile("\\btek\\s*par[çc]a\\b|\\b(?:t[üu]rk[çc]e\\s*dublaj|altyaz[ıi]l[ıi])(?:\\s+(?:full\\s*hd|hd|4k|1080p|720p|2160p))*\\s+izle\\b", CI);
    /** A film site's own name ("yerlifilm", "hdfilmcehennemi", "filmmodu"): its " - Yerli Film" segment is dropped with the site. */
    private static final Pattern FILM_HOST = compile("film|movie|sinema", CI);
    /** Only a watch page counts: its address ends in "...-izle" (lists, genres, actors and search pages do not). */
    private static final Pattern WATCH_SLUG = compile("/[^/?#]+-izle/?(?:[?#].*)?$", CI);
    /** Pages about many films or about the site: lists, genres, an actor's films, search, sign-in, news. */
    private static final Pattern LIST_PAGE = compile("\\b(film(ler|leri)|dizi(ler|leri)|movies|liste(si)?|arama|sonu[çc]lar[ıi]|giri[şs]|kay[ıi]t|haber|news|t[üu]r[üu]?)\\b", CI);

    /** Rewrites ways of writing a season or episode into the ones read below: "İkinci Sezon" → "2. Sezon", "Season IV" → "Season 4". */
    static String canonical(String t) {
        t = IPTV_PREFIX.matcher(t).replaceFirst("");
        t = digits(t);   // Arabic and Persian digits
        t = SERIES_PREFIX.matcher(t).replaceFirst("");   // "مسلسل …", "سریال …": the word "series" before the name
        String before = t;
        boolean filmLike = BRACKET_YEAR.matcher(t).find() || FILM_WORD.matcher(t).find() || PELICULA.matcher(t).find();
        for (Pattern f : FOREIGN_SE) t = f.matcher(t).replaceAll(SE);
        for (Pattern f : FOREIGN_SEASON) t = f.matcher(t).replaceAll(SN);
        if (!filmLike) for (Pattern f : FOREIGN_EP) t = f.matcher(t).replaceAll(EP);
        t = APPLE_SE.matcher(t).replaceAll("S$1E$2");
        if (!t.equals(before)) t = SPACES.matcher(t).replaceAll(" ").trim();
        Matcher we = WORD_EPISODE.matcher(t);   // "Stranger Things: Chapter Five: …", "Chernobyl – Episode One: …"
        StringBuffer wb = new StringBuffer();
        while (we.find()) {
            int n = java.util.Arrays.asList(WORD_NUMBERS).indexOf(we.group(2).toLowerCase(Locale.ROOT)) + 1;
            boolean named = !t.substring(0, we.start()).replaceAll("[\\s:|–—-]+$", "").trim().isEmpty();   // a show before it
            we.appendReplacement(wb, n > 0 && named && !filmLike ? "Episode " + n : Matcher.quoteReplacement(we.group()));
        }
        we.appendTail(wb);
        t = wb.toString();
        Matcher m = ORDINAL_SEASON.matcher(t);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String w = m.group(1).toLowerCase(new Locale("tr")).replace("ucuncu", "üçüncü").replace("dorduncu", "dördüncü").replace("besinci", "beşinci").replace("altinci", "altıncı");
            int n = java.util.Arrays.asList(ORDINALS).indexOf(w) + 1;
            m.appendReplacement(b, n > 0 ? n + ". Sezon" : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(b);
        t = b.toString();
        m = ROMAN_SEASON.matcher(t);
        b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, m.group(1) + " " + roman(m.group(2)));
        m.appendTail(b);
        t = b.toString();
        m = ROMAN_DASH.matcher(t);   // anime: "Mob Psycho 100 II - 03" is season 2
        if (m.find()) t = m.group(1) + " S" + roman(m.group(2)) + " - " + m.group(3) + t.substring(m.end());
        t = PART_EPISODE.matcher(t).replaceAll("Season $1");   // "Part 2 - Episode 4" (Money Heist): a season
        t = S_COMMA_EP.matcher(t).replaceAll("S$1E$2");   // "S4, Ep2"
        t = HASH_EPISODE.matcher(t).replaceAll("$1 Bölüm $2");   // "Bizimkiler #5 | …"
        return t;
    }

    /** Arabic-Indic and Persian digits as 0–9. */
    static String digits(String t) {
        StringBuilder b = null;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            int d = c >= '\u0660' && c <= '\u0669' ? c - '\u0660' : c >= '\u06F0' && c <= '\u06F9' ? c - '\u06F0' : -1;
            if (d < 0) { if (b != null) b.append(c); continue; }
            if (b == null) b = new StringBuilder(t.substring(0, i));
            b.append((char) ('0' + d));
        }
        return b == null ? t : b.toString();
    }

    static int roman(String r) {
        int n = 0, last = 0;
        for (int i = r.length() - 1; i >= 0; i--) {
            int v = "IVX".indexOf(Character.toUpperCase(r.charAt(i)));
            v = v == 0 ? 1 : v == 1 ? 5 : 10;
            n += v < last ? -v : v;
            last = Math.max(last, v);
        }
        return n;
    }

    private static Parsed parse0(String title, String page) {
        Parsed p = new Parsed();
        String t = canonical(title == null ? "" : title.trim());
        String host = hostWord(page);

        // drop segments that only name the site ("Dizibox", "Netflix.com")
        StringBuilder kept = new StringBuilder();
        for (String seg : SEPARATORS.split(t)) {
            String s = seg.trim();
            if (s.isEmpty()) continue;
            String low = s.toLowerCase(Locale.ROOT).replace(" ", "");
            if (!host.isEmpty() && (low.equals(host) || low.startsWith(host + ".") || low.equals("www." + host))) continue;
            if (low.matches("[a-z0-9-]+\\.(com|net|org|tv|co|io|me|cc|xyz|live|site|pw|to)(\\.[a-z]{2})?")) continue;
            String norm = norm(s);
            if (!norm.isEmpty() && (CHANNELS.contains(norm) || (!host.isEmpty() && norm.equals(norm(host))))) continue;
            if (BANNER.matcher(s).matches()) continue;   // "Yeni Sezon | Arka Sokaklar 680. Bölüm": a banner, not the name
            if (kept.length() > 0) kept.append(" - ");
            kept.append(s);
        }
        t = kept.toString();
        Matcher pre = compile("^([^:]{2,24}):\\s+(.+)$").matcher(t);
        if (pre.find() && CHANNELS.contains(norm(pre.group(1)))) t = pre.group(2);   // "Prime Video: The Boys"

        // a file name: drop the extension, dots and underscores become spaces, all-lowercase gets capitals
        boolean scene = FILE_NAME.matcher(t).find();
        boolean file = scene || VIDEO_EXT.matcher(t).find();
        boolean tagged = false, released = false;
        if (file) {
            released = RELEASE_TAGS.matcher(t).find() || RESOLUTION.matcher(t).find();   // 720p, WEB-DL: a release
            tagged = scene || RELEASE_TAGS.matcher(t).find() || RESOLUTION.matcher(t).find();
            t = VIDEO_EXT.matcher(t).replaceAll("");
            if (scene) t = t.replace('.', ' ').replace('_', ' ');
            t = RELEASE_TAGS.matcher(t).replaceAll(" ").replaceAll("\\s+", " ").trim();
        }

        if (TRAILER.matcher(t).find() || ABOUT.matcher(t).find() || MUSIC.matcher(t).find() || LIVE.matcher(t).find()) {
            p.show = clean(t);
            return p;
        }

        Matcher pk = SEASON_PACK_WORDS.matcher(t);
        if (pk.find()) {
            Parsed r = series(p, t, pk.start(), num(pk.group(1) != null ? pk.group(1) : pk.group(2)), 0);
            r.episode = 0;
            return r;
        }

        // series
        for (Pattern pat : SEASON_EPISODE) {
            Matcher m = pat.matcher(t);
            if (m.find()) return series(p, t, m.start(), num(m.group(1)), num(m.group(2)));
        }
        for (Pattern pat : EPISODE) {
            Matcher m = pat.matcher(t);
            if (m.find()) {
                if (FILM_WORD.matcher(t).find()) { p.show = clean(t); return p; }   // "Eşkıya Filmi Bölüm 1": a film in parts
                return series(p, t, m.start(), urlSeason(page), num(m.group(1)));
            }
        }
        if (scene && released) {   // a release file: "Ezel.E45.720p.WEB-DL.mkv" (not "BMW.E46.M3.Exhaust.Sound.mp4")
            Matcher fe = FILE_EPISODE.matcher(t);
            if (fe.find()) return series(p, t, fe.start(), urlSeason(page), num(fe.group(1)));
        }
        // anime releases come as files, or as titles that keep the group tag or the resolution
        boolean release = file || t.startsWith("[") || RESOLUTION.matcher(t).find();
        if (release) {
            String a = t.replaceAll("^\\s*\\[[^\\]]*\\]\\s*", "")
                    .replaceAll("[\\[(](?!(?:19|20)\\d\\d[\\])])[^\\])]*[\\])]", " ").replaceAll("\\s+", " ").trim();
            Matcher d = DASH_EPISODE.matcher(a);
            if (d.find() && !d.group(2).matches("(19|20)\\d\\d")) {   // "Name - 2019" is a year, not episode 2019
                String name = d.group(1);
                int season = -1;
                Matcher sn = compile("\\s+S(\\d{1,2})$", CI).matcher(name);
                if (sn.find()) { season = num(sn.group(1)); name = name.substring(0, sn.start()); }
                return series(p, name, -1, season, num(d.group(2)));
            }
        }
        if (scene || file) {
            Matcher sp = SEASON_PACK.matcher(t);
            if (sp.find()) {
                Parsed r = series(p, t, sp.start(), num(sp.group(1) != null ? sp.group(1) : sp.group(2)), 0);
                r.episode = 0;
                return r;
            }
        }
        String url = page == null ? "" : page;
        for (Pattern pat : URL_SEASON_EPISODE) {
            Matcher m = pat.matcher(url);
            if (m.find()) return series(p, generic(t, host) ? slugName(url, m.start()) : t, -1, num(m.group(1)), num(m.group(2)));
        }
        Matcher ue = URL_EPISODE.matcher(url);
        if (ue.find()) return series(p, generic(t, host) ? slugName(url, ue.start()) : t, -1, urlSeason(page), num(ue.group(1)));

        // film: a year, or the word film / movie
        boolean filmWord = FILM_WORD.matcher(t).find() || FILM_WORD.matcher(url).find() || URL_FILM.matcher(url).find();
        int[] y = filmYear(t);
        boolean bracketed = y != null && y[1] > 0 && "([".indexOf(t.charAt(y[1] - 1)) >= 0;
        boolean eventYear = y != null && !filmWord && !bracketed
                && (DATED_YEAR.matcher(t).find() || EVENT_WORD.matcher(t).find() || (file && !tagged));
        if (y != null && !eventYear) {
            p.kind = FILM;
            p.year = y[0];
            String before = t.substring(0, y[1]).replaceAll("[(\\[]\\s*$", "");
            p.show = cleanWith(before, NOISE_KEEP_FILM);   // an English "Movie" before the year is the name's: The Lego Movie
            if (p.show.isEmpty()) p.show = clean(t.substring(y[2]));
            if (p.show.isEmpty()) { p.show = String.valueOf(y[0]); p.year = 0; }   // "2012 filmi": the year is the name
            return p;
        }
        if (y == null && !filmWord && FILM_CUE.matcher(t).find()) filmWord = true;   // "Tek Parça izle", "Türkçe Dublaj izle": a film site
        if (y == null && !filmWord && FILM_HOST.matcher(host).find() && WATCH_SLUG.matcher(url).find()
                && !generic(t, host) && !LIST_PAGE.matcher(t).find()) filmWord = true;   // "Dağ II Full HD İzle" on yerlifilm.../dag-2-izle
        if (filmWord && y == null && !LIST_PAGE.matcher(t).find()) {   // not a list, a genre, search or a news story
            // the name is the first part: "Sintel - Blender Open Movie", "Ölümlü Dünya 2 Filmi İzle - Netflix"
            String first = t.split("\\s+[|–—-]\\s+")[0];
            String name = clean(first);
            if (name.isEmpty()) name = clean(t);
            if (!name.isEmpty()) {   // "Film İzle - Full HD Film İzle": only the site's slogan, no film
                p.kind = FILM;
                p.show = name;
                return p;
            }
        }
        p.show = clean(t);
        if (p.show.isEmpty()) p.show = host.isEmpty() ? "" : capitalise(host);
        return p;
    }

    /** The film's year: one in brackets wins ("Blade Runner 2049 (2017)"), else the last one. {year, start, end}. */
    private static int[] filmYear(String t) {
        Matcher m = YEAR.matcher(t);
        int[] last = null;
        while (m.find()) {
            int[] y = {num(m.group(1)), m.start(), m.end()};
            if (y[0] > LAST_YEAR) continue;   // Blade Runner 2049
            if (m.start() > 0 && "([".indexOf(t.charAt(m.start() - 1)) >= 0) return y;
            last = y;
        }
        return last;
    }

    /** The season in the address, or -1. */
    private static int urlSeason(String page) {
        if (page == null) return -1;
        Matcher m = URL_SEASON.matcher(page);
        if (!m.find()) return -1;
        return num(m.group(1) != null ? m.group(1) : m.group(2));
    }

    private static Parsed series(Parsed p, String t, int at, int season, int episode) {
        p.kind = SERIES;
        if (season < 0) {   // unknown: look for it anywhere in the title   // "Yalı Çapkını 2. Sezon Finali - 79. Bölüm", "Muhteşem Yüzyıl 139. Bölüm (4. Sezon)"
            Matcher a = ANY_SEASON.matcher(t);
            if (a.find()) {
                for (int g = 1; g <= 4; g++) if (a.group(g) != null) { int n = num(a.group(g)); if (n > 0) season = n; break; }
            }
        }
        p.season = season < 0 ? 1 : season;   // S00E01 is a special: season 0
        p.episode = episode;
        String name = at >= 0 ? t.substring(0, at) : t;
        name = ANY_SEASON.matcher(name).replaceAll(" ");
        p.show = clean(name);
        if (p.show.isEmpty() && at >= 0) {
            // "S01E02 - Pilot | Show": the name may follow the episode marker
            String[] after = SEPARATORS.split(t.substring(at));
            if (after.length > 1) p.show = clean(after[after.length - 1]);
        }
        return p;
    }

    /** Address folders that hold episodes rather than name a show. */
    private static final Pattern SLUG_FOLDER = compile("(b[oö]l[uü]mler?|izle|dizi(ler)?|video(lar)?|episodes?|watch|series|tv|show|sezon(lar)?|seasons?)", CI);

    /** Name from an address slug: /dizi/breaking-bad-2-sezon-5-bolum → Breaking Bad. */
    private static String slugName(String url, int end) {
        String s = url.substring(0, Math.max(0, end));
        String[] parts = s.split("/");
        for (int i = parts.length - 1; i >= 0; i--) {   // the nearest folder that is a name, not "bolumler" or "izle"
            String w = parts[i].replace('-', ' ').replace('_', ' ').trim();
            if (w.isEmpty() || SLUG_FOLDER.matcher(w).matches() || w.contains(".")) continue;
            return capitalise(w);
        }
        return "";
    }

    /** "Breaking Bad 2. Sezon izle -" → "Breaking Bad". */
    static String clean(String s) { return cleanWith(s, NOISE); }

    private static String cleanWith(String s, Pattern noise) {
        if (s == null) return "";
        String c = noise.matcher(s).replaceAll(" ");
        c = c.replaceAll("[\\[(][^\\])]*[\\])]", " ");         // (2008), [HD]
        c = c.replaceAll("\\s+", " ").trim();
        String before = c;
        c = c.replaceAll("^[\\s|:,.–—-]+|[\\s|:,.–—(\\[-]+$", "").trim();
        int at = c.isEmpty() ? -1 : before.indexOf(c);
        if (at >= 0 && at + c.length() < before.length() && before.charAt(at + c.length()) == '.'
                && (c.matches("(?s)(.*\\s)?(\\p{Lu}|Jr|Sr|Dr|Mr|Mrs|Ms|St|Bros|Vol|Prof)") || c.matches("(?s)(.*\\s)?(\\p{Lu}\\.)+\\p{Lu}"))) c = c + ".";   // and "G.O.R.A."   // "Behzat Ç.", "Sherlock Jr."
        return c;
    }

    /** "TRT İzle" → "trtizle": lower case, no accents, letters and digits only. */
    private static String norm(String s) {
        String n = java.text.Normalizer.normalize(s.toLowerCase(Locale.forLanguageTag("tr")).replace('ı', 'i'), java.text.Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "").replaceAll("[^a-z0-9]", "");
    }

    private static String hostWord(String page) {
        if (page == null) return "";
        Matcher m = compile("^[a-z]+://(?:www\\.|m\\.)?([^/:?#]+)", CI).matcher(page.trim());
        if (!m.find()) return "";
        String h = m.group(1).toLowerCase(Locale.ROOT);
        int dot = h.indexOf('.');
        return dot > 0 ? h.substring(0, dot) : h;
    }

    private static String capitalise(String s) { return capitalise(s, Locale.ROOT); }

    private static String capitalise(String s, Locale loc) {
        StringBuilder b = new StringBuilder();
        for (String w : s.split(" ")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(w.substring(0, 1).toUpperCase(loc)).append(w.substring(1));
        }
        return b.toString();
    }

    private static int num(String s) { try { return Integer.parseInt(s); } catch (Exception e) { return 0; } }

    /** Same show whatever the case, accents or punctuation: "The Office" == "the office". */
    static String showKey(String kind, String show) {
        String s = show == null ? "" : show.toLowerCase(Locale.forLanguageTag("tr")).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return kind + "|" + s;
    }
}
