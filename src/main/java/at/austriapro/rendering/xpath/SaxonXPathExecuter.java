/*
 * The MIT License (MIT)
 *
 * Copyright (c) 2015-2026 AUSTRIAPRO
 */
package at.austriapro.rendering.xpath;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.util.xml.JRXPathExecuter;
import net.sf.saxon.dom.DocumentWrapper;
import net.sf.saxon.s9api.ItemType;
import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.SaxonApiException;
import net.sf.saxon.s9api.XPathCompiler;
import net.sf.saxon.s9api.XPathExecutable;
import net.sf.saxon.s9api.XPathSelector;
import net.sf.saxon.s9api.XdmAtomicValue;
import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmValue;

/**
 * JasperReports XPath executer based on Saxon-HE, as a replacement for the default Xalan based
 * executer. The XPath expressions are evaluated in XPath 1.0 backwards compatibility mode, and the
 * results are converted like in the Xalan based executer of JasperReports 6.5.1: a node-set
 * results in its first node, a boolean in a {@link Boolean}, a number in a {@link Double} and
 * everything else in its string value.<br>
 * Instances are not thread-safe - JasperReports creates one instance per data source.
 */
public class SaxonXPathExecuter implements JRXPathExecuter
{
  private static final Processor PROCESSOR = new Processor (false);

  private final XPathCompiler m_aCompiler;
  private final Map <String, XPathExecutable> m_aExecutables = new HashMap <> ();
  private Document m_aLastDocument;
  private DocumentWrapper m_aLastDocumentWrapper;

  public SaxonXPathExecuter ()
  {
    m_aCompiler = PROCESSOR.newXPathCompiler ();
    m_aCompiler.setBackwardsCompatible (true);
  }

  private static final class NodeListImpl implements NodeList
  {
    private final List <Node> m_aNodes;

    NodeListImpl (final List <Node> aNodes)
    {
      m_aNodes = aNodes;
    }

    public Node item (final int nIndex)
    {
      return nIndex >= 0 && nIndex < m_aNodes.size () ? m_aNodes.get (nIndex) : null;
    }

    public int getLength ()
    {
      return m_aNodes.size ();
    }
  }

  private XdmNode _wrap (final Node aContextNode)
  {
    final Document aDoc = aContextNode.getNodeType () == Node.DOCUMENT_NODE ? (Document) aContextNode
                                                                             : aContextNode.getOwnerDocument ();
    if (aDoc != m_aLastDocument)
    {
      m_aLastDocumentWrapper = new DocumentWrapper (aDoc, aDoc.getDocumentURI (), PROCESSOR.getUnderlyingConfiguration ());
      m_aLastDocument = aDoc;
    }
    return new XdmNode (m_aLastDocumentWrapper.wrap (aContextNode));
  }

  private XdmValue _evaluate (final Node aContextNode, final String sExpression) throws SaxonApiException
  {
    XPathExecutable aExecutable = m_aExecutables.get (sExpression);
    if (aExecutable == null)
    {
      aExecutable = m_aCompiler.compile (sExpression);
      m_aExecutables.put (sExpression, aExecutable);
    }
    final XPathSelector aSelector = aExecutable.load ();
    aSelector.setContextItem (_wrap (aContextNode));
    return aSelector.evaluate ();
  }

  private static Node _getDomNode (final XdmItem aItem)
  {
    if (aItem instanceof final XdmNode aNode && aNode.getExternalNode () instanceof final Node aDomNode)
      return aDomNode;
    return null;
  }

  public NodeList selectNodeList (final Node aContextNode, final String sExpression) throws JRException
  {
    try
    {
      final List <Node> aNodes = new ArrayList <> ();
      for (final XdmItem aItem : _evaluate (aContextNode, sExpression))
      {
        final Node aDomNode = _getDomNode (aItem);
        if (aDomNode != null)
          aNodes.add (aDomNode);
      }
      return new NodeListImpl (aNodes);
    }
    catch (final SaxonApiException ex)
    {
      throw new JRException ("Failed to select nodes for XPath expression '" + sExpression + "'", ex);
    }
  }

  public Object selectObject (final Node aContextNode, final String sExpression) throws JRException
  {
    try
    {
      final XdmValue aValue = _evaluate (aContextNode, sExpression);
      if (aValue.size () == 0)
        return null;

      final XdmItem aFirst = aValue.itemAt (0);
      if (aFirst.isNode ())
        return _getDomNode (aFirst);

      final XdmAtomicValue aAtomic = (XdmAtomicValue) aFirst;
      if (ItemType.BOOLEAN.matches (aAtomic))
        return Boolean.valueOf (aAtomic.getBooleanValue ());
      if (ItemType.NUMERIC.matches (aAtomic))
        return Double.valueOf (aAtomic.getDoubleValue ());
      return aAtomic.getStringValue ();
    }
    catch (final SaxonApiException ex)
    {
      throw new JRException ("Failed to evaluate XPath expression '" + sExpression + "'", ex);
    }
  }
}
