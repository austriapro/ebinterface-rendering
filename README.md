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
