/*
 * The MIT License (MIT)
 *
 * Copyright (c) 2015-2026 AUSTRIAPRO
 */
package at.austriapro.rendering.xpath;

import java.io.InputStream;

import javax.xml.XMLConstants;

import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.util.JRXmlUtils;

/**
 * Creates the DOM that is used as the XPath data source of the reports. The reports address
 * elements and attributes by their unprefixed local names, independent of the namespace and
 * prefix used in the ebInterface document. Therefore the document is parsed namespace aware and
 * copied into a document without any namespaces: all elements and attributes only keep their
 * local name and all namespace declarations are dropped.
 */
public final class LocalNameDocumentHelper
{
  private LocalNameDocumentHelper ()
  {}

  private static void _copyChildrenRecursive (final Node aSrcParent, final Node aDstParent, final Document aDstDoc)
  {
    for (Node aChild = aSrcParent.getFirstChild (); aChild != null; aChild = aChild.getNextSibling ())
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
            // On a name clash after removing the prefixes, the first attribute wins
            if (!aDstElement.hasAttribute (sName))
              aDstElement.setAttribute (sName, aAttr.getValue ());
          }
          aDstParent.appendChild (aDstElement);
          _copyChildrenRecursive (aChild, aDstElement, aDstDoc);
          break;
        }
        case Node.TEXT_NODE:
        case Node.CDATA_SECTION_NODE:
          aDstParent.appendChild (aDstDoc.createTextNode (aChild.getNodeValue ()));
          break;
        default:
          // Comments, processing instructions etc. are not relevant for the reports
          break;
      }
    }
  }

  private static String _getLocalName (final Node aNode)
  {
    final String sLocalName = aNode.getLocalName ();
    return sLocalName != null ? sLocalName : aNode.getNodeName ();
  }

  /**
   * Parse the provided XML and create a copy of it without namespaces.
   *
   * @param aIS
   *        The input stream to read from. May not be <code>null</code>.
   * @return The document with only local names. Never <code>null</code>.
   * @throws JRException
   *         If parsing fails
   */
  public static Document parseWithLocalNamesOnly (final InputStream aIS) throws JRException
  {
    // Namespace aware, with the parser settings of JasperReports
    final Document aSrcDoc = JRXmlUtils.parse (aIS, true);
    final Document aDstDoc = JRXmlUtils.createDocumentBuilder (false).newDocument ();
    _copyChildrenRecursive (aSrcDoc, aDstDoc, aDstDoc);
    return aDstDoc;
  }
}
