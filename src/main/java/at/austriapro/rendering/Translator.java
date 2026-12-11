/*
 * The MIT License (MIT)
 *
 * Copyright (c) 2015-2022 AUSTRIAPRO
 */
package at.austriapro.rendering;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xnap.commons.i18n.I18n;
import org.xnap.commons.i18n.I18nFactory;

/**
 * Created by paul on 12/18/15.
 */
public class Translator
{
  private static final Logger LOGGER = LoggerFactory.getLogger (Translator.class);

  private static final I18n TEXTS;

  static
  {
    TEXTS = I18nFactory.getI18n (Translator.class, "Messages");
  }

  /**
   * Translate the given key. In case to translation was not possible (because
   * no key entry could be found in the properties file, the I18n returns the
   * key again - in this case log an error, but continue with the key-value as
   * translation
   *
   * @param key
   *        Key
   * @param locale
   *        Locale to use
   * @return Never <code>null</code>
   */
  public static String translate (final String key, final Locale locale)
  {
    if (key == null || key.isEmpty ())
      return "";

    if (locale == null)
      throw new IllegalArgumentException ("Unable to proceed with empty locale");

    final String transKey = key.toUpperCase (Locale.ROOT);
    // The key usually comes from the rendered document - never log line breaks from it
    final String sLogKey = transKey.replace ('\r', '_').replace ('\n', '_');

    if (LOGGER.isDebugEnabled ())
      LOGGER.debug ("Translating key " + sLogKey);

    final String translation;
    // The I18n instance is shared - locale and lookup must not interleave with other threads
    synchronized (TEXTS)
    {
      TEXTS.setLocale (locale);
      translation = TEXTS.tr (transKey);
    }

    if (translation.equals (transKey))
      LOGGER.error ("Unable to translate key " + sLogKey + " - now taking the key value as translation");
    return translation;
  }
}
