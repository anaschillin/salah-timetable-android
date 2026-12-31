# PDFBox's optional JPEG 2000 image decoder is absent by design.
# Imports read selectable text only and reject image-only pages.
-dontwarn com.gemalto.jp2.JP2Decoder

# Check the optimized code too. The packaging exclusion only handles non-class files.
-checkdiscard class org.bouncycastle.pqc.**
-checkdiscard class io.github.anaschillin.salah.ui.PreviewUpdater**
-checkdiscard class io.github.anaschillin.salah.ui.PreviewUpdateJob**
