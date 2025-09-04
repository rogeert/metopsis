package com.metopsis.api.io.info.stream.enums;


import com.metopsis.api.util.EnumUtils;
import lombok.Getter;

import java.util.List;

@Getter
public enum Language {
    EN("en", "eng", "English", List.of("anglais")),
    ES("es", "spa", "Spanish", List.of("español", "castellano")),
    FR("fr", "fra", "French", List.of("fre", "français", "european, fre")),
    DE("de", "deu", "German", List.of("ger", "deutsch")),
    IT("it", "ita", "Italian", List.of("italiano")),
    PT("pt", "por", "Portuguese", List.of("português", "brasileiro")),
    RU("ru", "rus", "Russian", List.of("русский")),
    ZH("zh", "zho", "Chinese", List.of(
            "chi", "zh-cn", "zh-hans", "zh-hant",
            "simplified, chi", "traditional, chi",
            "simplified chinese", "traditional chinese", "中文", "mandarin")),
    JA("ja", "jpn", "Japanese", List.of("日本語", "nihongo")),
    KO("ko", "kor", "Korean", List.of("한국어", "조선말")),
    AR("ar", "ara", "Arabic", List.of("العربية")),
    HI("hi", "hin", "Hindi", List.of("हिन्दी")),
    TR("tr", "tur", "Turkish", List.of("türkçe")),
    NL("nl", "nld", "Dutch", List.of("dut", "nederlands", "vlaams")),
    SV("sv", "swe", "Swedish", List.of("svenska")),
    PL("pl", "pol", "Polish", List.of("polski")),
    UK("uk", "ukr", "Ukrainian", List.of("українська")),
    FA("fa", "fas", "Persian", List.of("farsi", "فارسی")),
    HE("he", "heb", "Hebrew", List.of("עברית")),
    EL("el", "ell", "Greek", List.of("ελληνικά")),
    SQ("sq", "sqi", "Albanian", List.of("alb", "shqip")),
    CS("cs", "ces", "Czech", List.of("cze", "čeština")),
    DA("da", "dan", "Danish", List.of("dansk")),
    FI("fi", "fin", "Finnish", List.of("suomi")),
    NO("no", "nor", "Norwegian", List.of("norsk", "bokmål", "nynorsk")),
    HU("hu", "hun", "Hungarian", List.of("magyar")),
    RO("ro", "ron", "Romanian", List.of("rum", "română")),
    BG("bg", "bul", "Bulgarian", List.of("български")),
    SR("sr", "srp", "Serbian", List.of("српски")),
    HR("hr", "hrv", "Croatian", List.of("hrvatski")),
    SL("sl", "slv", "Slovenian", List.of("slovenščina")),
    SK("sk", "slk", "Slovak", List.of("slo", "slovenčina")),
    ET("et", "est", "Estonian", List.of("eesti")),
    LV("lv", "lav", "Latvian", List.of("latviešu")),
    LT("lt", "lit", "Lithuanian", List.of("lietuvių")),
    TH("th", "tha", "Thai", List.of("ไทย")),
    VI("vi", "vie", "Vietnamese", List.of("tiếng việt")),
    ID("id", "ind", "Indonesian", List.of("bahasa indonesia")),
    MS("ms", "msa", "Malay", List.of("bahasa melayu")),
    SW("sw", "swa", "Swahili", List.of("kiswahili")),
    AF("af", "afr", "Afrikaans", List.of()),
    GA("ga", "gle", "Irish", List.of("gaeilge")),
    CY("cy", "cym", "Welsh", List.of("cymraeg")),
    IS("is", "isl", "Icelandic", List.of("ice", "íslenska")),
    MT("mt", "mlt", "Maltese", List.of("malti")),
    UNKNOWN("und", "und", "Unknown", List.of());

    private final String iso639_1;
    private final String iso639_2;
    private final String name;
    private final List<String> aliases;

    Language(String iso639_1, String iso639_2, String name, List<String> aliases) {
        this.iso639_1 = iso639_1;
        this.iso639_2 = iso639_2;
        this.name = name;
        this.aliases = aliases;
    }

    public static Language fromIso639_1(String iso639_1) {
        return EnumUtils.fromValue(
                Language.class,
                language -> language.iso639_1.equals(iso639_1),
                null
        );
    }

    public static Language fromIso639_2(String iso639_2) {
        return EnumUtils.fromValue(
                Language.class,
                language -> language.iso639_2.equals(iso639_2),
                null
        );
    }

    public static Language fromName(String name) {
        return EnumUtils.fromValue(
                Language.class,
                language -> language.name.equals(name),
                null
        );
    }

    public static Language fromAny(String value) {
        return EnumUtils.fromValue(
                Language.class,
                language -> language.iso639_1.equalsIgnoreCase(value) || language.iso639_2.equalsIgnoreCase(value) || language.name.equalsIgnoreCase(value),
                null
        );
    }

    public static Language fromMultipleValues(List<String> values) {

        return EnumUtils.fromValue(
                Language.class,
                lang -> {
                    for (String value : values) {
                        if (lang.iso639_1.equalsIgnoreCase(value) || lang.iso639_2.equalsIgnoreCase(value) || lang.name.equalsIgnoreCase(value) || lang.aliases.contains(value))
                            return true;
                    }
                    return false;
                },
                UNKNOWN
        );
    }
}
