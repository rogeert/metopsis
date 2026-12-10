package com.metopsis.server.library;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NameParserTest {

  private static String describe(Optional<MediaIdentity> identity) {
    return identity
        .map(i -> switch (i) {
          case MediaIdentity.Movie m -> "movie|" + m.title() + "|" + year(m.year());
          case MediaIdentity.Episode e ->
              "episode|" + e.show() + "|" + year(e.year()) + "|" + e.season() + "|" + e.episode() + "|" + e.title().orElse("");
        })
        .orElse("none");
  }

  private static String year(OptionalInt year) {
    return year.isPresent() ? Integer.toString(year.getAsInt()) : "";
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "in/Inception.2010.1080p.BluRay.x264-GRP.mkv; movie|Inception|2010",
        "in/The Matrix (1999).mkv; movie|The Matrix|1999",
        "in/1917 (2019) [1080p].mkv; movie|1917|2019",
        "in/2001 A Space Odyssey.mkv; movie|2001 A Space Odyssey|",
        "in/Blade_Runner_2049_2017_2160p_UHD_HDR.mkv; movie|Blade Runner 2049|2017",
        "Movies/Arrival (2016)/arrival.mkv; movie|Arrival|2016",
        "in/[YTS] Dune.Part.Two.2024.WEB-DL.mkv; movie|Dune Part Two|2024",
        "in/Charlotte's Web.mkv; movie|Charlotte's Web|",
        "in/Severance.S01E03.In.Perpetuity.1080p.WEB-DL.mkv; episode|Severance||1|3|In Perpetuity",
        "in/Doctor.Who.2005.S01E01.Rose.mkv; episode|Doctor Who|2005|1|1|Rose",
        "in/The Office (US) - 2x05 - Halloween.mkv; episode|The Office (US)||2|5|Halloween",
        "in/show.s1e12.mkv; episode|show||1|12|",
        "in/Friends S10E17E18 1080p.mkv; episode|Friends||10|17|",
        "Shows/Doctor Who (2005)/Season 1/S01E02.mkv; episode|Doctor Who|2005|1|2|",
        "Shows/Severance/S02/S02E01 - Hello Ms Cobel.mkv; episode|Severance||2|1|Hello Ms Cobel",
        "S01E01.mkv; none",
        "in/1080p.mkv; movie|1080p|",
      })
  void guessesFromTheNameAndTheFolders(String path, String expected) {
    assertEquals(expected, describe(NameParser.identify(Path.of(path))), path);
  }
}
