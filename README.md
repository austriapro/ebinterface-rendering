![ebInterface Logo](https://github.com/pliegl/ebinterface/blob/master/site/images/logo.jpg?raw=true "ebInterface e-Invoice standard")

# ebInterface Rendering

The goal of ebInterface rendering is to provide an API, allowing to transform a given ebInterface XML representation to a PDF document.

Using [ebInterface Web](https://github.com/austriapro/ebinterface-web) a user may easily upload a given ebInterface XML instance and transform it to a downloadable PDF document.

## Code style

For this project the Google code style is used. Please [download the code style file](https://code.google.com/p/google-styleguide/source/browse/trunk/intellij-java-google-style.xml) and set it in your IDE, before you commit to the repository. 

:green_heart: Pull requests are greatly appreciated and welcomed.

# News and noteworthy

v2.0.0 - work in progress
* Java 21 is now the minimum requirement (was Java 1.8)
* Removed the ZUGFeRD support (`ZugferdRenderer`, the packages `at.austriapro.rendering.postprocessor` and `at.austriapro.rendering.schema`) together with the ZUGFeRD sample report.
  This also removes the XML parsing of `ZugferdPostprocessor`, which was vulnerable to XML External Entity (XXE) attacks in v1.0.0 and v1.0.1
* Replaced Xalan with Saxon-HE for evaluating the XPath expressions of the reports (`SaxonXPathExecuterFactory`, activated in `jasperreports.properties`)
* Updated Saxon-HE to 13.1
* The XML document is now handed to the reports without namespaces, so that elements and attributes are always matched by their local name.
  This fixes reductions being shown as surcharges ("Zuschlag" instead of "Abschlag") for ebInterface documents that use a namespace prefix
* Excluded the transitive dependencies `stax:stax-api` and `xml-apis:xml-apis`, which clash with the JDK module `java.xml`
* Updated to JasperReports 6.21.5, which creates the PDFs with OpenPDF instead of iText 2.1.7
  * The reports no longer use `printWhenGroupChanges` with a group of the main dataset inside list components, which newer JasperReports versions reject
  * Address blocks in HTML markup end with a non-breaking space, because newer JasperReports versions drop a trailing `<br>` and the blank line after each block would be lost
  * Added `com.google.zxing:core` explicitly, as it is an optional dependency of JasperReports needed for QR codes
* Removed the unused dependencies PDFBox and xmpcore, and excluded the unused transitive dependencies for charts, JSON/XML data binding and the barcode4j command line
* The jaspersoft repositories are no longer needed
* Updated Batik to 1.20
* Security: field values of the documents are now HTML encoded within the HTML markup text fields of the sample reports, so that a document cannot inject links or formatting into the PDF
* Security: the XML to render is parsed with a parser from [Apache Commons Secure XML](https://commons.apache.org/proper/commons-secure-xml/) that never resolves external resources and additionally rejects any DOCTYPE, independent of the JasperReports configuration
* Fixed a `StackOverflowError` for very deeply nested XML documents
* `Translator` no longer writes line breaks from the document into the log and is now thread-safe
* Fixed the VAT rate of line items and reductions not being shown, if the text did not fit into the cell, e.g. `(AA) 13,00` (issue #2)
* All text and attribute values of the XML document are trimmed before rendering, and values consisting only of whitespace are treated as not present

v1.0.1 - 2022-10-12
* Added the MIT licence header to all source files
* Added an explicit dependency on Xalan 2.7.2, which is used by JasperReports for the XPath expressions of the reports
* Added the jaspersoft repositories, which are required for the iText 2.1.7 version used by JasperReports
* Updated Saxon-HE to 11.4, PDFBox to 1.8.17 and Batik to 1.15

v1.0.0 - 2019-10-01
* Initial release on Maven Central
* Java 1.8 is the minimum requirement
* `BaseRenderer` renders an ebInterface XML document with a JasperReports report (JasperReports 6.5.1) into a PDF/A-1a document
* `ZugferdRenderer` creates a ZUGFeRD PDF/A-3 document with the embedded ZUGFeRD XML
* Codes such as units of measure and document types can be translated into English and German with `Translator`
* Barcodes and QR codes are supported in the reports
* Sample reports for ebInterface 4.1, 4.3 and 5.0 as well as for ZUGFeRD are contained in the test resources
