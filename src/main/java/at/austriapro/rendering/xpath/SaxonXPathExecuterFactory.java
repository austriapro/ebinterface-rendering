/*
 * The MIT License (MIT)
 *
 * Copyright (c) 2015-2026 AUSTRIAPRO
 */
package at.austriapro.rendering.xpath;

import net.sf.jasperreports.engine.util.xml.JRXPathExecuter;
import net.sf.jasperreports.engine.util.xml.JRXPathExecuterFactory;

/**
 * Factory for {@link SaxonXPathExecuter}. Activated via the JasperReports property
 * <code>net.sf.jasperreports.xpath.executer.factory</code> in <code>jasperreports.properties</code>.
 */
public class SaxonXPathExecuterFactory implements JRXPathExecuterFactory
{
  public JRXPathExecuter getXPathExecuter ()
  {
    return new SaxonXPathExecuter ();
  }
}
