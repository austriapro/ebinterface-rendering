/*
 * The MIT License (MIT)
 *
 * Copyright (c) 2015-2026 AUSTRIAPRO
 */
package at.austriapro.rendering.xpath;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.commons.xml.secure.SecureDocumentBuilderFactory;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import net.sf.jasperreports.engine.JRException;

/**
 * Creates the DOM that is used as the XPath data source of the reports. The reports address
 * elements and attributes by their unprefixed local names, independent of the namespace and
 * prefix used in the ebInterface document. Therefore the document is parsed namespace aware and
 * copied into a document without any namespaces: all elements and attributes only keep their
 * local name and all namespace declarations are dropped. All text and attribute values are trimmed and
 * values that are empty afterwards are dropped, so that e.g. <code>&lt;DeliveryID&gt; &lt;/DeliveryID&gt;</code>
 * is handled as if no value was present.<br>
 * The XML usually comes from an untrusted source. It is therefore parsed with a parser that does
 * not accept a DOCTYPE and does not resolve any external resources, independent of the
 * JasperReports configuration.
 */
public final class LocalNameDocumentHelper
{
  private static final String FEATURE_DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";

  private LocalNameDocumentHelper ()
  {}

  private record CopyTask (Node aSrcParent, Node aDstParent)
  {}

  private static String _getLocalName (final Node aNode)
  {
    final String sLocalName = aNode.getLocalName ();
    return sLocalName != null ? sLocalName : aNode.getNodeName ();
  }

  private static DocumentBuilder _createSecureDocumentBuilder () throws ParserConfigurationException
  {
    // Never resolves external resources and limits entity expansion
    final DocumentBuilderFactory aDBF = SecureDocumentBuilderFactory.newNSInstance ();
    aDBF.setIgnoringComments (true);
    // ebInterface documents never need a DOCTYPE - reject it instead of only neutralising it
    aDBF.setFeature (FEATURE_DISALLOW_DOCTYPE, true);
    final DocumentBuilder aDB = aDBF.newDocumentBuilder ();
    // Report problems only via the exception, not on stderr
    aDB.setErrorHandler (new ErrorHandler ()
    {
      public void warning (final SAXParseException ex)
      {
        // ignore
      }

      public void error (final SAXParseException ex) throws SAXException
      {
        throw ex;
      }

      public void fatalError (final SAXParseException ex) throws SAXException
      {
        throw ex;
      }
    });
    return aDB;
  }

  /**
   * Copy all relevant children of the source document into the destination document. The copy is
   * done with an explicit work list instead of recursion, so that deeply nested documents cannot
   * cause a {@link StackOverflowError}.
   */
  private static void _copyChildren (final Document aSrcDoc, final Document aDstDoc)
  {
    final Deque <CopyTask> aTasks = new ArrayDeque <> ();
    aTasks.push (new CopyTask (aSrcDoc, aDstDoc));
    while (!aTasks.isEmpty ())
    {
      final CopyTask aTask = aTasks.pop ();
      for (Node aChild = aTask.aSrcParent ().getFirstChild (); aChild != null; aChild = aChild.getNextSibling ())
      {
        switch (aChild.getNodeType ())
        {
          case Node.ELEMENT_NODE:
          {
            final Element aDstElement = aDstDoc.createElement (_getLocalName (aChild));
            final NamedNodeMap aAttrs = aChild.getAttributes ();
            for (int i = 0; i < aAttrs.getLength (); ++i)
            {
              final Attr aAttr = (Attr) aAttrs.item (i);
              if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals (aAttr.getNamespaceURI ()))
                continue;
              final String sName = _getLocalName (aAttr);
              final String sValue = aAttr.getValue ().trim ();
              // On a name clash after removing the prefixes, the first attribute wins
              if (!sValue.isEmpty () && !aDstElement.hasAttribute (sName))
                aDstElement.setAttribute (sName, sValue);
            }
            aTask.aDstParent ().appendChild (aDstElement);
            aTasks.push (new CopyTask (aChild, aDstElement));
            break;
          }
          case Node.TEXT_NODE:
          case Node.CDATA_SECTION_NODE:
          {
            final String sText = aChild.getNodeValue ().trim ();
            // An element without text is read as null by the reports
            if (!sText.isEmpty ())
              aTask.aDstParent ().appendChild (aDstDoc.createTextNode (sText));
            break;
          }
          default:
            // Comments, processing instructions etc. are not relevant for the reports
            break;
        }
      }
    }
  }

  /**
   * Parse the provided XML and create a copy of it without namespaces.
   *
   * @param aIS
   *        The input stream to read from. May not be <code>null</code>.
   * @return The document with only local names. Never <code>null</code>.
   * @throws JRException
   *         If parsing fails, e.g. because the document contains a DOCTYPE
   */
  public static Document parseWithLocalNamesOnly (final InputStream aIS) throws JRException
  {
    try
    {
      final DocumentBuilder aDB = _createSecureDocumentBuilder ();
      final Document aSrcDoc = aDB.parse (new InputSource (aIS));
      final Document aDstDoc = aDB.newDocument ();
      _copyChildren (aSrcDoc, aDstDoc);
      return aDstDoc;
    }
    catch (final ParserConfigurationException | SAXException | IOException ex)
    {
      throw new JRException ("Failed to parse the xml document.", ex);
    }
  }
}
