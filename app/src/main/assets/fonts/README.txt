Inter.ttf is a subset of Inter 4.001 (variable font, axes opsz 14-32 and wght 100-900), SIL Open Font License 1.1,
full text in OFL.txt. Glyphs the keyboard never draws were removed (876 KB down to 173 KB). Both axes, kerning,
the glyph shapes and the copyright and license records in the name table are unchanged.

Original file: git show 84d49c8:app/src/main/assets/fonts/Inter.ttf (or the Inter 4.001 release from github.com/rsms/inter).

Regenerate, using fonttools in a throwaway virtualenv:
  pyftsubset Inter-original.ttf --name-IDs='*' --name-languages='*' --output-file=Inter.ttf --unicodes=\
  U+0020-007E,U+00A0-00FF,U+0100-017F,U+0218-021B,U+02C6,U+02DC,U+2010-2015,U+2018-2022,U+2026,U+2030,\
  U+2032-2033,U+2039-203A,U+20A0-20BF,U+2116,U+2122,U+2190-2193,U+2212
That is Basic Latin, Latin-1, Latin Extended-A, Romanian comma-below letters, dashes, curly quotes, bullet,
ellipsis, per mille, currency signs (euro, rupee, ...), trade mark, arrows and the minus sign.

Check: FontSubsetTest (./gradlew testDebugUnitTest) fails if a key label, an alternate or a shifted label is missing
from the font, or if the weight axis is gone.
