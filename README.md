![ebInterface Logo](https://github.com/pliegl/ebinterface/blob/master/site/images/logo.jpg?raw=true "ebInterface e-Invoice standard")

# ebInterface Rendering

The goal of ebInterface rendering is to provide an API, allowing to transform a given ebInterface XML representation to a PDF document.

Using [ebInterface Web](https://github.com/austriapro/ebinterface-web) a user may easily upload a given ebInterface XML instance and transform it to a downloadable PDF document.

## Code style

For this project the Google code style is used. Please [download the code style file](https://code.google.com/p/google-styleguide/source/browse/trunk/intellij-java-google-style.xml) and set it in your IDE, before you commit to the repository. 

:green_heart: Pull requests are greatly appreciated and welcomed.

# News and noteworthy

v2.0.0 - work in progress
* Java 21 is now the minimum requirement
* Replaced Xalan with Saxon-HE for evaluating the XPath expressions of the reports (`SaxonXPathExecuterFactory`, activated in `jasperreports.properties`)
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
