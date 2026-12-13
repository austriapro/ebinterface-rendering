# Proposal: rendering ebInterface with the ph-pdf-layout script language instead of JasperReports

* **Status:** proposal, not implemented
* **Date:** 2026-12-13
* **Scope:** the layout of `ebInterface_6p1.jrxml` (ebInterface 6.1 input only)

## Motivation

The PDF visualisation of ebInterface invoices is currently created with JasperReports from JRXML
templates that read the invoice XML via XPath (Saxon). The proposal is to create the same layout with
the XML script language of [ph-pdf-layout](https://github.com/phax/ph-pdf-layout) (module
`ph-pdf-layout-script`, currently developed on the branch `feature/script-language`; specification in
`docs/script-language.md` of that repository). A Java converter turns the invoice into maps and lists, and
the script describes the layout with loops, conditions, macros and functions.

Expected benefits:

* Amounts are calculated with `BigDecimal` instead of `java.lang.Float`.
* Values are escaped automatically instead of manual HTML encoding.
* Labels, formats and colours are parameters of the script with defaults, so they can be changed or
  translated without changing the template.
* No JasperReports and Saxon dependency; the layout engine is Apache PDFBox based.
* The evaluation is limited (duration, sizes, nesting depth), so untrusted invoices cannot block the server.

## Feasibility

An analysis of all JRXML templates of `ebinterface-web` and `ebinterface-rendering` found the port
feasible. None of them uses subreports, scriptlets, charts, crosstabs or resource bundles. The bands,
`jr:list` sub-datasets, print conditions, HTML markup, sum variables, number and date formats, the page
counter ("Seite X von Y"), Open Sans and tagged PDF map directly to features of the script language.
Absolute positioning is approximated by horizontal and vertical boxes, and lines by borders, so the
result has the same content and visual structure, but not pixel-identical output.

Decisions taken so far:

| Topic | Decision |
|-------|----------|
| Template | `ebInterface_6p1.jrxml` (note: `ebinterface-web` currently uses `ebInterface.jrxml`) |
| Tab stops (`tabStopWidth` with `\t`) | replaced by label/value tables |
| Rotated text "Zahlen mit Code" | horizontal text |
| EPC QR code | created in Java with zxing (error correction M, same payload) and passed as PNG data URL |
| Logo | passed as data URL, shown with `<image fit="contain">` in 180 x 69 |
| PDF/A | set by the Java caller; PDF/A-1a is not available in ph-pdf-layout, PDF/A-3a is |

The rest of this document is the detailed plan: the input data model, the layout structure, the texts
and formats, the test strategy, the work breakdown, the risks and the open questions.

# Port plan

Source template: `ebinterface-web/ebinterface-web/src/main/resources/reports/ebInterface_6p1.jrxml`
(below: `jrxml:<line>`). Spec: `ph-pdf-layout/docs/script-language.md`. Pattern to imitate:
`ph-pdf-layout-script/src/test/resources/scripts/reference/en16931.xml` + `PLScriptEn16931ReferenceTest.java`.

Decisions already taken (input to this plan): only ebInterface 6.1 input; tab stops become label/value
tables; the rotated "Zahlen mit Code" becomes horizontal text; the EPC QR code is created in Java (zxing,
error correction M, same payload as `jrxml:1474-1484`) and passed as PNG data URL; the logo is passed as
data URL and shown with `fit="contain"` in 180 x 69; the PDF/A level (3a) is set by the Java caller.

## 0. Facts about the current Jasper rendering that the port must reproduce

| Topic | Jasper behaviour | Source |
|-------|------------------|--------|
| Locale | `REPORT_LOCALE = Locale.GERMAN` (`de`, not `de-AT`) | `BaseRenderer.java:39,64` |
| XML access | XPath (Saxon, backwards compatible mode) on a copy of the document with all namespaces stripped (`LocalNameDocumentHelper`) | `BaseRenderer.java:65-66`, `jasperreports.properties`, `xpath/SaxonXPathExecuter.java` |
| Multi-valued XPath | `selectObject` returns the **first** node only. So `Description`, `Phone`, `Email`, `/Invoice/AdditionalInformation`, `BeneficiaryAccount` (main dataset) and `ArticleNumber[@...]` show only the first occurrence | `SaxonXPathExecuter.selectObject` |
| Number parsing | XML text parsed with pattern `#,###,##0.##` / `Locale.ENGLISH` into `java.lang.Float` (precision ~7 digits) | `BaseRenderer.java:36-37,68-69`, all `class="java.lang.Float"` fields |
| Date parsing | `yyyy-MM-dd` into `java.util.Date` | `BaseRenderer.java:35,67` |
| Fonts | Open Sans (font extension `fonts.xml`, Identity-H, embedded); report default style Open Sans 10 | `jrxml:10`, `ebinterface-rendering/src/main/resources/fonts.xml` |
| Export | tagged, tag language `de`, author "Mustermann GmbH", PDF/A-1a, sRGB ICC profile; title/subject not set | `BaseRenderer.java:77-91` |
| Code translation | `Translator.translate(code, locale)`: key upper-cased, looked up in `Messages_de.properties`; a missing key returns the **upper-cased key** (e.g. `CREDITMEMO`) and logs an error | `Translator.java`, used at `jrxml:1385` (unit) and `jrxml:2250` (document type) |
| Logo in production | `ebinterface-web` passes `logo = null` (`StartForm.java:152`, `LabsForm.java:152`, `XRechnungToEbiForm.java:360`) and currently uses `reports/ebInterface.jrxml`, not the 6.1 template (`ValidationApplication.java:70`) | |

## 1. Input data model

Conventions: keys camelCase; absent XML element = key missing or `null` (the converter should drop empty
strings to `null` - Jasper treats an empty element as non-null and would print the label with an empty
value; see open question Q12). Types: `String`, `BigDecimal` (all amounts, rates, quantities),
`LocalDate`, `Boolean`, `List`, `Map`. All XPaths are relative to the namespace-stripped document.

Top-level variables passed to `createLayout`:

```
invoice : Map                      (required)
logo    : String data URL | null   ($P{senderLogo}, jrxml:177, jrxml:830)
labels, units, documentTypes, formats, theme : Map  (optional overrides of the <param> defaults)
```

### 1.1 `invoice`

```
invoice
├── invoiceNumber        String      /Invoice/InvoiceNumber                         document.invoicenumber   jrxml:181
├── invoiceDate          LocalDate   /Invoice/InvoiceDate                           document.invoicedate     jrxml:184
├── currency             String      /Invoice/@InvoiceCurrency                      document.currency        jrxml:196
│                                    (also subdataset param p_document_currency, jrxml:1418,1636,1771)
├── totalGrossAmount     BigDecimal  /Invoice/TotalGrossAmount                      document.totalgrossamount jrxml:199
├── prepaidAmount        BigDecimal  /Invoice/PrepaidAmount                         document.PrepaidAmount   jrxml:202
├── roundingAmount       BigDecimal  /Invoice/RoundingAmount                        document.RoundingAmount  jrxml:205
├── payableAmount        BigDecimal  /Invoice/PayableAmount                         document.PayableAmount   jrxml:208
├── comment              String      /Invoice/Comment                               document.comment         jrxml:217
├── additionalInformation String     /Invoice/AdditionalInformation (FIRST only,    additionalinfo           jrxml:572
│                                    text content, @Key ignored)                    -> see Q5
├── detailsHeaderDescription String  /Invoice/Details/HeaderDescription             document.headerdescription jrxml:211
├── detailsFooterDescription String  /Invoice/Details/FooterDescription             document.footerdescription jrxml:214
│                                    (document.FooterDescription jrxml:220 is a duplicate, only used as null test at jrxml:1036)
│
├── biller               Party       /Invoice/Biller/...                            biller.*                 jrxml:311-387
├── invoiceRecipient     Party       /Invoice/InvoiceRecipient/...                  invoicerecipient.*       jrxml:388-470
├── orderingParty        Party|null  /Invoice/OrderingParty/...                     orderingparty.*          jrxml:471-547
├── delivery             Delivery|null /Invoice/Delivery                            delivery.*               jrxml:240-310
│
├── itemGroups           List<ItemGroup>   main query /Invoice/Details/ItemList/ListLineItem   jrxml:178-180
│                                          grouped by ../HeaderDescription (group ItemGroup jrxml:782-818)
├── reductionsAndSurcharges List<DocReduction>  subDataset "Reduction"             jrxml:40-73
├── taxes                List<Tax>          subDataset "taxes"                      jrxml:15-39
├── belowTheLineItems    List<Btl>          subDataset "belowtheline"               jrxml:117-131
├── relatedDocuments     List<RelatedDoc>   subDataset "relateddocuments"           jrxml:74-93
├── payment              Payment|null       /Invoice/PaymentMethod                  jrxml:548-604
└── paymentConditions    PaymentConditions|null /Invoice/PaymentConditions          jrxml:187-194, 229-234
```

Derived booleans of the template become script expressions, no data needed:

| Template field | XPath | Script expression |
|----------------|-------|-------------------|
| `document.hasReductionSurcharge` jrxml:223 | `boolean(.../Reduction) or ...Surcharge or ...OtherVATableTax` | `not empty (invoice.reductionsAndSurcharges)` |
| `document.hasPaymentConditions` jrxml:229 | `boolean(/Invoice/PaymentConditions)` | `invoice.paymentConditions ne null` |
| `document.hasDiscount` jrxml:232 | `boolean(/Invoice/PaymentConditions/Discount)` | `not empty (invoice.paymentConditions.discounts)` |
| `document.hasRelatedDocuments` jrxml:235 | `boolean(CancelledOriginalDocument) or boolean(RelatedDocument)` | `not empty (invoice.relatedDocuments)` |
| `payment.hasNoPayment` jrxml:575 | `boolean(/Invoice/PaymentMethod/NoPayment)` | `invoice.payment.noPayment` (Boolean, see below) |
| `detail.hasbaseqty` jrxml:635 | `boolean(UnitPrice[@BaseQuantity])` | `line.baseQuantity ne null` |

### 1.2 `Party` (biller, invoiceRecipient, orderingParty) and `Address`, `Contact`

`<P>` = `/Invoice/Biller`, `/Invoice/InvoiceRecipient` or `/Invoice/OrderingParty`.

```
Party
├── vatID                    String   <P>/VATIdentificationNumber                       *.vatid         jrxml:311,388,471
├── orderReference           Map|null
│   ├── orderID              String   <P>/OrderReference/OrderID                        *.orderid       jrxml:314,391,474
│   ├── referenceDate        LocalDate <P>/OrderReference/ReferenceDate                 *.orderdate     jrxml:317,394,477
│   └── description          String   <P>/OrderReference/Description                    *.orderDescription jrxml:320,397,480
├── fbnr                     String   <P>/FurtherIdentification[@IdentificationType="FBNR"] (first)  jrxml:323,400,483
├── dvr                      String   <P>/FurtherIdentification[@IdentificationType="DVR"]  (first)  jrxml:326,403,486
├── address                  Address  <P>/Address
├── contact                  Contact|null <P>/Contact
├── invoiceRecipientsBillerID String  /Invoice/Biller/InvoiceRecipientsBillerID  (biller only)       jrxml:385
├── billersInvoiceRecipientID String  /Invoice/InvoiceRecipient/BillersInvoiceRecipientID (recipient only) jrxml:462
├── accountingArea           String   /Invoice/InvoiceRecipient/AccountingArea (recipient only)     jrxml:465
├── subOrganizationID        String   /Invoice/InvoiceRecipient/SubOrganizationID (recipient only)  jrxml:468
└── billersOrderingPartyID   String   /Invoice/OrderingParty/BillersOrderingPartyID (ordering party only) jrxml:545

Address                                (<A> = <P>/Address, /Invoice/Delivery/Address, ListLineItem/Delivery/Address)
├── gln                      String   <A>/AddressIdentifier[@AddressIdentifierType="GLN"] (first)
├── proprietaryAddressID     String   <A>/AddressIdentifier[@AddressIdentifierType="ProprietaryAddressID"] (first)
├── duns                     String   <A>/AddressIdentifier[@AddressIdentifierType="DUNS"] (first)
├── name                     String   <A>/Name
├── tradingName              String   <A>/TradingName   (not used for the line delivery address, jrxml:665-688)
├── street                   String   <A>/Street
├── poBox                    String   <A>/POBox
├── town                     String   <A>/Town
├── zip                      String   <A>/ZIP
├── country                  String   <A>/Country  (text content = country name, @CountryCode is not used)
├── phone                    String   <A>/Phone  (first only)
├── email                    String   <A>/Email  (first only)
└── additionalInformation    List<Map{key: String|null, value: String}>   <A>/AdditionalInformation (all, @Key)

Contact                                (<C> = <P>/Contact, /Invoice/Delivery/Contact, ListLineItem/Delivery/Contact)
├── salutation               String   <C>/Salutation
├── name                     String   <C>/Name
├── phone                    String   <C>/Phone (first only)
├── email                    String   <C>/Email (first only)
└── additionalInformation    List<Map{key, value}>   <C>/AdditionalInformation (all)
```

Field references for Address/Contact: biller jrxml:329-384, recipient jrxml:406-461, ordering party
jrxml:489-544, document delivery jrxml:252-307, line delivery jrxml:656-708.

The `*.AdditionalInformation` fields (jrxml:288-294, 365-371, 442-448, 525-531, 689-695) are XPath 2
`string-join(for $a in ... return if ($a/@Key) then concat($a/@Key, ': ', $a) else string($a), '\n')`.
**Computed in the script** (recommended): `[a.key ne null ? a.key + ': ' + a.value : a.value for a in x.additionalInformation]`, joined with `'\n'`.

### 1.3 `Delivery` (document level and line level)

```
Delivery
├── deliveryID               String     Delivery/DeliveryID        delivery.deliveryid jrxml:240 | detail.Delivery.DeliveryID jrxml:650
├── date                     LocalDate  Delivery/Date              delivery.deliverydate jrxml:243 | detail.Delivery.Date jrxml:653
├── period                   Map|null   (document level only)
│   ├── fromDate             LocalDate  /Invoice/Delivery/Period/FromDate   jrxml:246
│   └── toDate               LocalDate  /Invoice/Delivery/Period/ToDate     jrxml:249
├── address                  Address|null
├── contact                  Contact|null
└── description              String     Delivery/Description       delivery.description jrxml:308 | detail.Delivery.Description jrxml:709
```

### 1.4 `ItemGroup` and `Line`

Jasper iterates all `ListLineItem` of all `ItemList`s as one record stream and starts a new group whenever
`../HeaderDescription` changes (jrxml:783); the group header is printed only if the value is not null
(jrxml:787). **Computed in Java**: one `ItemGroup` per `ItemList`, but consecutive `ItemList`s with an
equal `HeaderDescription` (including both null) are merged into one group, which is exactly the Jasper
grouping.

```
ItemGroup
├── headerDescription        String     ItemList/HeaderDescription    detail.headerdescription jrxml:605
└── lines                    List<Line>

Line                                    (context: ListLineItem)
├── positionNumber           String     PositionNumber                detail.posnumber     jrxml:608
├── description              String     Description (FIRST only)      detail.description   jrxml:611   -> Q4
├── articleNumbers           List<Map{type: String|null, value: String}>  ArticleNumber (+ @ArticleNumberType)
│                                       script takes the first of type GTIN (jrxml:614), PZN (617),
│                                       BillersArticleNumber (620), InvoiceRecipientsArticleNumber (623)
├── quantity                 BigDecimal Quantity                      detail.quantity      jrxml:647
├── unit                     String     Quantity/@Unit                detail.unit          jrxml:644
├── unitPrice                BigDecimal UnitPrice                     detail.unitprice     jrxml:641
├── baseQuantity             BigDecimal UnitPrice/@BaseQuantity       detail.baseqty       jrxml:638
├── vatRate                  BigDecimal TaxItem/TaxPercent            detail.vatrate       jrxml:626
├── vatCategoryCode          String     TaxItem/TaxPercent/@TaxCategoryCode  detail.vatcode jrxml:629
├── taxComment               String     TaxItem/Comment               detail.TAXComment    jrxml:769
├── lineItemAmount           BigDecimal LineItemAmount                detail.lineitemamount jrxml:632
├── delivery                 Delivery|null  Delivery                  detail.Delivery.*    jrxml:650-711
├── billersOrderReference    OrderLineRef|null  BillersOrderReference  jrxml:712-723
├── invoiceRecipientsOrderReference OrderLineRef|null  InvoiceRecipientsOrderReference  jrxml:724-735
├── additionalInformation    List<Map{key, value}>  AdditionalInformation (all)
│                                       script picks: SerialNumber [1],[2] (jrxml:736-741), ChargeNumber [1],[2]
│                                       (742-747), first of AlternativeQuantity (748), Size (751), Weight (754),
│                                       Boxes (757), Color (760), "Skala 7" (763), "Skala 8" (766); other keys are not shown
└── reductionsAndSurcharges  List<LineReduction>   subDataset "lineZUAB" jrxml:153-176, data source jrxml:1420:
                                        ReductionAndSurchargeListLineItemDetails/(ReductionListLineItem |
                                        SurchargeListLineItem | OtherVATableTaxListLineItem), document order

OrderLineRef
├── orderID                  String     .../OrderID              jrxml:712 / 724
├── referenceDate            LocalDate  .../ReferenceDate        jrxml:715 / 727
├── description              String     .../Description          jrxml:718 / 730
└── orderPositionNumber      String     .../OrderPositionNumber  jrxml:721 / 733

LineReduction
├── type                     String     name(.) -> 'reduction' (ReductionListLineItem), 'surcharge'
│                                       (SurchargeListLineItem), 'other-vatable-tax' (OtherVATableTaxListLineItem)   lin.zuab.name jrxml:173
├── baseAmount               BigDecimal BaseAmount | TaxableAmount      lin.zuab.BaseAmount jrxml:158
├── amount                   BigDecimal Amount | TaxAmount              lin.zuab.Amount     jrxml:161
├── percentage               BigDecimal Percentage | TaxPercent         lin.zuab.Percentage jrxml:164
├── comment                  String     Comment                         lin.zuab.Comment    jrxml:167
└── taxID                    String     TaxID (only OtherVATableTaxListLineItem has it)  lin.zuab.TaxID jrxml:170
```

### 1.5 Document level lists

```
DocReduction                            (/Invoice/ReductionAndSurchargeDetails/(Reduction | Surcharge | OtherVATableTax), document order)
├── type                     String     name(.) -> 'reduction' | 'surcharge' | 'other-vatable-tax'   reduction.parentname jrxml:45
├── baseAmount               BigDecimal BaseAmount | TaxableAmount     reduction.baseamount  jrxml:48
├── percentage               BigDecimal Percentage | TaxPercent        reduction.percentage  jrxml:51
├── amount                   BigDecimal Amount | TaxAmount             reduction.amount      jrxml:54
├── comment                  String     Comment                        reduction.comment     jrxml:57
├── taxID                    String     TaxID                          reduction.TaxID       jrxml:60
├── vatRate                  BigDecimal TaxItem/TaxPercent             reduction.vatrate     jrxml:63
│                                       (null for OtherVATableTax: it has TaxPercent directly, which goes to percentage)
└── vatCategoryCode          String     TaxItem/TaxPercent/@TaxCategoryCode  reduction.TaxCategoryCode jrxml:66

Tax                                     (/Invoice/Tax/TaxItem | /Invoice/Tax/OtherTax, document order)
├── type                     String     'tax-item' | 'other-tax' (not used by the layout, but cheap and useful)
├── taxableAmount            BigDecimal TaxableAmount                  tax.taxedamount jrxml:20  (UNUSED by the layout)
├── taxPercent               BigDecimal TaxPercent                     tax.vatrate     jrxml:23
├── taxCategoryCode          String     TaxPercent/@TaxCategoryCode    tax.code        jrxml:29
├── taxAmount                BigDecimal TaxAmount                      tax.amount      jrxml:26
└── comment                  String     Comment                        tax.comment     jrxml:32

Btl                                     (/Invoice/Details/BelowTheLineItem)
├── description              String     Description                    btl.Description    jrxml:122
├── lineItemAmount           BigDecimal LineItemAmount                 btl.LineItemAmount jrxml:125
└── reason                   String     Reason                         btl.Reason         jrxml:128

RelatedDoc                              (/Invoice/CancelledOriginalDocument | /Invoice/RelatedDocument, document order)
├── cancelled                Boolean    name(.) = 'CancelledOriginalDocument'   relateddocument.parentname jrxml:78
├── invoiceNumber            String     InvoiceNumber                  jrxml:81
├── invoiceDate              LocalDate  InvoiceDate                    jrxml:84
├── documentType             String     DocumentType (raw code, translated in the script)  jrxml:87
└── comment                  String     Comment                        jrxml:90
```

### 1.6 `Payment` and `PaymentConditions`

```
Payment                                 (/Invoice/PaymentMethod)
├── comment                  String     /Invoice/PaymentMethod/Comment                   beneficiaryaccount.Comment jrxml:551
├── noPayment                Boolean    boolean(/Invoice/PaymentMethod/NoPayment)        payment.hasNoPayment jrxml:575
├── paymentReference         String     .../UniversalBankTransaction/PaymentReference    beneficiaryaccount.PaymentReference jrxml:548
├── beneficiaryAccounts      List<Account>  .../UniversalBankTransaction/BeneficiaryAccount (all; subDataset "bankaccounts" jrxml:94-116)
│                                       The footer and the QR code use the FIRST account (main-dataset fields jrxml:554-562)
├── epcQrCode                String     PNG data URL, computed in Java (see below); null if accounts[0].iban is null
├── sepaDirectDebit          Map|null
│   ├── type                 String     SEPADirectDebit/Type               sepa.Type             jrxml:578
│   ├── bic                  String     SEPADirectDebit/BIC                sepa.BIC              jrxml:581
│   ├── iban                 String     SEPADirectDebit/IBAN               sepa.IBAN             jrxml:584
│   ├── bankAccountOwner     String     SEPADirectDebit/BankAccountOwner   sepa.BankAccountOwner jrxml:587
│   ├── creditorID           String     SEPADirectDebit/CreditorID         sepa.CreditorID       jrxml:590
│   ├── mandateReference     String     SEPADirectDebit/MandateReference   sepa.MandateReference jrxml:593
│   └── debitCollectionDate  LocalDate  SEPADirectDebit/DebitCollectionDate sepa.DebitCollectionDate jrxml:596
└── paymentCard              Map|null
    ├── primaryAccountNumber String     PaymentCard/PrimaryAccountNumber   card.PrimaryAccountNumber jrxml:599
    └── cardHolderName       String     PaymentCard/CardHolderName         card.CardHolderName       jrxml:602

Account
├── bankName                 String     BankName        beneficiaryaccount.BankName      jrxml:107
├── bankCode                 String     BankCode        beneficiaryaccount.BankCode      jrxml:110
├── bic                      String     BIC             beneficiaryaccount.BIC           jrxml:104 (main: 560)
├── bankAccountNr            String     BankAccountNr   beneficiaryaccount.BankAccountNr jrxml:113
├── iban                     String     IBAN            beneficiaryaccount.IBAN          jrxml:101 (main: 557)
└── owner                    String     BankAccountOwner beneficiaryaccount.name         jrxml:98  (main: 554)

PaymentConditions                       (/Invoice/PaymentConditions)
├── dueDate                  LocalDate  DueDate          document.DueDate        jrxml:187
├── minimumPayment           BigDecimal MinimumPayment   document.MinimumPayment jrxml:193
├── comment                  String     Comment          document.PaymentComment jrxml:190
└── discounts                List<Discount>   Discount (subDataset "PaymentConditions" jrxml:132-152)
    ├── paymentDate          LocalDate  PaymentDate      paycond.PaymentDate jrxml:137
    ├── baseAmount           BigDecimal BaseAmount       paycond.BaseAmount  jrxml:140
    ├── percentage           BigDecimal Percentage       paycond.Percentage  jrxml:143
    ├── amount               BigDecimal Amount           paycond.Amount      jrxml:146
    └── comment              String     Comment          paycond.Comment     jrxml:149
```

Note: in Jasper the `beneficiaryaccount.*` fields have the same names in the main dataset (first account,
jrxml:554-571) and in the subdataset (each account, jrxml:98-115). In the data model there is only the
list; the script uses `invoice.payment.beneficiaryAccounts[0]` for the footer.

### 1.7 Values computed by the template

| Value | Template | Where | Recommendation |
|-------|----------|-------|----------------|
| `taxablebeforediscount` = sum of all `LineItemAmount` | variable jrxml:772-775 | **script** | `sum (flatten ([g.lines for g in invoice.itemGroups]), 'lineItemAmount')` in a global `<let>` |
| `sumsurcharge` = Σ sign · (amount ?: percentage·base/100), sign Reduction −1, Surcharge +1, OtherVATableTax 0 | jrxml:69-72, 779-781, return value jrxml:1947 | **script** | function `docReductionAmount (r)` (amount or computed) + `<let name="sumSurcharge" value="sum ([(r.type eq 'reduction' ? -1 : r.type eq 'surcharge' ? 1 : 0) * docReductionAmount (r) for r in ...])"/>` |
| Net amount = taxablebeforediscount + sumsurcharge | jrxml:1602 | **script** | (there is no net total in ebInterface 6.1, so it stays computed) |
| `sumvat` = Σ `TaxAmount` of TaxItem and OtherTax | jrxml:35-38, 776-778, 1638 | **script** | `sum (invoice.taxes, 'taxAmount')` |
| Displayed reduction amount when only percentage and base exist | jrxml:2012 | **script** | same function `docReductionAmount` |
| AdditionalInformation "Key: value" lines | jrxml:288-294 etc. | **script** | function `aiLines (list)` |
| Party / delivery / line description blocks (string concatenations) | jrxml:856-880, 890-916, 927-948, 959-983, 1294-1347 | **script** | functions that build a list of lines and `join (..., '\n')` |
| Unit code -> text | `Translator`, jrxml:1385 | **script** | `<param name="units">` with the 26 entries of `Messages_de.properties`; fallback `upper (code)` = Jasper fallback |
| Document type -> text | `Translator`, jrxml:2250 | **script** | `<param name="documentTypes">` (`INVOICE: 'Rechnung', ORDER: 'Bestellung'`), fallback `upper (code)`; see Q6 |
| EPC payload + QR image | jrxml:1473-1485 | **Java** (decided) | payload exactly as below, zxing `QRCodeWriter`, `EncodeHintType.ERROR_CORRECTION = M`, PNG, `data:image/png;base64,...` |
| Header "Preis\npro" depends on `hasbaseqty` | jrxml:1184-1185 | **script** | `anyBaseQuantity` = any line has `baseQuantity`; see Q3 |

EPC payload (Java), from jrxml:1474-1484, with `acc = beneficiaryAccounts[0]`:

```java
final String sPayload = "BCD\n001\n1\nSCT\n" +
                        (acc.bic == null ? "" : acc.bic) + "\n" +
                        (acc.owner == null ? "" : acc.owner) + "\n" +
                        acc.iban + "\n" +
                        (payable == null || currency == null ? "" : currency + payable.setScale (2, RoundingMode.HALF_UP).toPlainString ()) + "\n" +
                        "\n" +
                        (paymentReference == null ? "" : paymentReference) + "\n";
```

(`String.format (Locale.ROOT, "%.2f", Float)` in Jasper; `BigDecimal.setScale (2, HALF_UP)` gives the
same text for 2-decimal amounts. Note: the reference goes into EPC line 10, the *structured* remittance
field, and a non-EUR currency gives an invalid EPC code - same as today.)

### 1.8 Template fields / parameters not used by the layout

| Item | Location | Note |
|------|----------|------|
| `tax.taxedamount` (`TaxableAmount`) | jrxml:20-22 | declared, never displayed |
| `document.FooterDescription` | jrxml:220-222 | duplicate of `document.footerdescription` (jrxml:214), only the null test at jrxml:1036 uses it |
| main dataset `beneficiaryaccount.BankName`, `.BankCode`, `.BankAccountNr` | jrxml:563-571 | only the subdataset fields of the same name are displayed (jrxml:2493-2496) |
| subdataset parameter `p_document_currency` of `Reduction`, `PaymentConditions`, `lineZUAB` | jrxml:41, 133, 154 | passed (jrxml:1418 etc.) but never used in these subdatasets |
| styles `SubTitle`, `Column header`, `Detail` | jrxml:12-14 | unused |
| `pattern="###,###,##0.00"` on the "Preis" header and on String-valued fields | jrxml:1176, 1246, 1398 | without effect (the expressions return Strings) |

ebInterface 6.1 data that the template does not show (for information, not ported): `@DocumentType`
(the title is always "Rechnungskopie"), `@DocumentTitle`, `@IsDuplicate`, `CurrencyExchangeInformation`,
`ItemList/FooterDescription`, `Classification`, other `AdditionalInformation` keys of lines, other
`FurtherIdentification` types, `@CountryCode`, `PaymentMethod/OtherPayment`, all but the first
`Description`/`Phone`/`Email`, `Extension`.

## 2. Layout structure

### 2.1 Page metrics (jrxml:3, 1440)

| Jasper | Value | PLScript |
|--------|-------|----------|
| page | 595 x **852** (not A4 = 842, see Q1) | `<pageset width="595" height="852">` or `size="A4"` |
| left / right margin | 56 / 56, column width 483 | `margin-left="56" margin-right="56"` |
| top margin | 85, no page header | `margin-top="85"` |
| bottom margin + page footer | 26 + 98 (footer band on every page, also on summary pages: `isSummaryWithPageHeaderAndFooter="true"`) | `margin-bottom="124"`; footer = `<box min-height="98" margin-bottom="26">` (ph-pdf-layout draws the footer inside the bottom margin, starting at the margin top, `PLPageSet.java:1190-1199`) |
| title band | first page only, height 104 (stretches) | first content elements of the page set |
| column header | repeated on each page | table `header-rows="1"` |
| detail | `splitType="Prevent"` jrxml:1234 | row `keep-together="100%"` |
| summary | `splitType="Immediate"`, directly after the last detail | normal (splittable) content after the table |

Document element:

```xml
<document xmlns="urn:com:helger:pdflayout:script:1.0" version="1.0" locale="#{language}" font-family="body"
          font-size="10" tagged="true" language="#{language}" title="..." author="..." align-to="text">
  <param name="language" default="'de'" />
  <param name="logo" required="false" />
  <param name="invoice" />            <!-- or plain global variable like en16931 -->
  <param name="formats" default="{date: 'dd.MM.yyyy', amount: '#,##0.00', plain: '0.00'}" />
  <param name="labels" default="{...section 3...}" />
  <param name="units" default="{C62: 'Stk. (Stück)', ...}" />
  <param name="documentTypes" default="{INVOICE: 'Rechnung', ORDER: 'Bestellung'}" />
  <param name="theme" default="{line: '1 black', text: '#000000'}" />
  <font-family id="body" fonts="'Open Sans', helvetica" />
  ...
```

`'Open Sans'` needs `ph-fonts-open-sans` on the runtime class path of the caller (in
ph-pdf-layout-script it is only a test dependency). Locale: use `de`, not `de-AT`: Jasper uses
`Locale.GERMAN`; for `de-AT` the CLDR data of the JDK may use a different grouping separator (verify if
`de-AT` is wanted).

Line widths: Jasper `<line>` and `<rectangle>` elements without `<graphicElement>` use the default pen of
1 pt black (no `graphicElement` exists in the file). The `<box><pen lineColor="#969696"/></box>` at
jrxml:1500-1502, 2430-2432, 2485-2487, 2512-2514 has no `lineWidth`, so (Jasper default 0) no visible
border is expected. Both to be confirmed against the Jasper reference PDF.

### 2.2 Footer (jrxml:1439-1516, band 98 x 483, on every page)

Jasper geometry (x/y relative to the band):

| Element | x | y | w | h | Font | Condition |
|---------|---|---|---|---|------|-----------|
| Transfer text "Überweisung an:" + tab stops 75 | 200 | 9 | 184 | 68 | 7 | `beneficiaryAccounts[0].iban != null` (jrxml:1498) |
| "Zahlen mit Code" (rotated left) | 394 | 10 | 13 | 64 | 8 | same (jrxml:1489) |
| rounded rectangle, radius 5 | 408 | 7 | 70 | 70 | - | same (jrxml:1463) |
| QR code | 411 | 10 | 65 | 65 | - | same (jrxml:1471) |
| "Seite N" right-aligned + " von M" left-aligned | 260 / 440 | 80 | 180 / 39 | 12 | 8 | always |

PLScript outline:

```xml
<footer>
  <box min-height="98" margin-bottom="26">
    <vbox>
      <if test="acc0.iban ne null">          <!-- let acc0 = invoice.payment.beneficiaryAccounts[0] -->
        <box margin-top="7">
          <hbox>
            <col width="200" />                                   <!-- empty gap -->
            <col width="184">  label/value table widths="75 109", font-size 7:
                 row "Überweisung an:" (colspan 2), Kontoinhaber, IBAN, BIC, Währung, Betrag, Zahlungsreferenz
                 (each row only if the value is not null, jrxml:1507-1513; Betrag = formatNumber (payable, '#,##0.00'))
            </col>
            <col width="*" />                                     <!-- 24 pt -->
            <col width="70">
              <box border="1 black" border-radius="5" padding="2.5" min-height="70">
                <image src="#{invoice.payment.epcQrCode}" width="65" height="65" />
              </box>
              <text font-size="8" text-align="center">#{labels.payWithCode}</text>   <!-- see Q2 -->
            </col>
            <col width="5" />
          </hbox>
        </box>
      </if>
      <text font-size="8" text-align="right" padding-right="4" replace-placeholders="true">
        #{labels.page} ${total-page-number} #{labels.pageOf} ${total-page-count}</text>
    </vbox>
  </box>
</footer>
```

Placement of the horizontal "Zahlen mit Code" is open (Q2): directly below the QR frame (recommended;
the footer then grows by one 8 pt line, ~11 pt, so `margin-bottom` must grow to ~135, or the page number
moves next to it) or left of the frame in a widened column taken from the transfer block.

### 2.3 Title area (jrxml:819-1040, first page only)

Jasper: right frame x=298 y=0 180x104 (logo 180x69 at y=0, "Rechnungskopie" Title style 20 pt bold at
y=71 h=33); left frame x=-1 y=22 482x75 whose elements all have `positionType="Float"`:

| Element | x | y | w | Condition | jrxml |
|---------|---|---|---|-----------|-------|
| Biller block (HTML, 9 pt, bold heading) | 0 | 0 | **482** | always | 848-881 |
| Recipient block | 0 | 15 | 250 | always | 882-917 |
| Delivery address block | 0 | 30 | 250 | `delivery.address.street != null` | 918-949 |
| Ordering party block | 299 | 15 | 183 | `orderingParty.address.street != null` | 950-984 |
| Info block (markup none, 9 pt, tab stops every 150) | 0 | 45 | 479 | always | 985-1018 |
| Comment block (HTML, 9 pt) | 0 | 60 | 479 | `comment != null || additionalInformation != null` | 1019-1037 |

Ambiguity: the biller block is 482 wide and starts at y=22, so long biller lines would overwrite the
logo/title frame (x>=298). Recommended port (Q7) - the biller block becomes the left column next to the
logo:

```xml
<!-- row 1 -->
<hbox>
  <col width="298"><box margin-top="22"> party block "biller" </box></col>
  <col width="180">
    <box min-width="180" min-height="71" h-align="left">
      <if test="not empty (logo)"><image src="#{logo}" width="180" height="69" fit="contain" /></if>
    </box>
    <text font-size="20" font-weight="bold" min-height="33" padding-right="4">#{labels.title}</text>
  </col>
  <col width="*" />                                                   <!-- 5 pt -->
</hbox>
<!-- row 2: recipient + delivery left, ordering party right -->
<hbox>
  <col width="250"><vbox> party block "invoiceRecipient"; if (delivery.address.street) party block "delivery" </vbox></col>
  <col width="49" />
  <col width="184"><if test="invoice.orderingParty.address.street ne null"> party block "orderingParty" </if></col>
</hbox>
<!-- row 3: info table, replaces the tab stops of jrxml:1000-1017 -->
<table widths="150 150 183" font-size="9"> ... </table>
<!-- row 4: comment block -->
```

Party block (macro `party`, params `heading`, `lines`): `<text font-weight="bold">heading</text>` +
`<text>#{join (lines, '\n')}</text>`, then a bottom spacing of one line (the trailing `&#160;` after the
last `<br>`, jrxml:880). The line lists (each line only if the value is not null, in this order):

* Biller (jrxml:857-879): name, tradingName, poBox, street, "zip town" (jrxml:861-863: zip and town
  each optional, line only if one exists), country, address AI lines, `FBNR: `, `DVR: `, `GLN: `,
  `DUNS: `, `Firmeneigene Kennung: `, `Telefon: `, `Email: `, `USt.-ID: `, `Kontakt Anrede: `,
  `Kontakt Name: `, `Kontakt Telefon: `, `Kontakt Email: `, contact AI lines,
  `Kennung beim Rechnungsempfänger: ` (InvoiceRecipientsBillerID).
* Recipient (jrxml:891-915): as biller up to the contact AI lines, then `Kennung beim Rechnungssteller: `
  (BillersInvoiceRecipientID), `Einkaufsorganisation: `, `Suborganisation: `.
* Ordering party (jrxml:960-982): as biller up to the contact AI lines, then
  `Kennung beim Rechnungssteller: ` (BillersOrderingPartyID).
* Delivery (jrxml:928-947): name, tradingName, poBox, street, zip town, country, address AI lines,
  `GLN: `, `DUNS: `, `Firmeneigene Kennung: `, `Telefon: `, `Email: `, `Lieferhinweis: ` (description),
  contact salutation/name/phone/email, contact AI lines (no FBNR/DVR/USt.-ID).

Info table (jrxml:1000-1017; `\t` = next column, the whole text is trimmed):

| Row condition | col 1 (150) | col 2 (150) | col 3 (183) |
|---------------|-------------|-------------|-------------|
| currency | `Währung:` | currency | |
| always | `Rechnungsnummer:` | invoiceNumber | `Vom: ` + invoiceDate (if any) |
| delivery.deliveryID | `Liefernummer:` | deliveryID | `Am: ` date, else `Von: ` from + `    Bis:` to (literally 4 spaces and no space after `Bis:`, jrxml:1004) |
| biller.orderReference.orderID | `Bestellnummer (R-Steller):` | orderID | `Vom: ` referenceDate |
| biller.orderReference.description | `Bestellhinweis (R-Steller):` | description, colspan 2 | |
| invoiceRecipient.orderReference.orderID | `Bestellnummer (R-Empfänger):` | ... | `Vom: ` ... |
| invoiceRecipient.orderReference.description | `Bestellhinweis (R-Empfänger):` | colspan 2 | |
| orderingParty.orderReference.orderID | `Bestellnummer (Besteller):` | ... | `Vom: ` ... |
| orderingParty.orderReference.description | `Bestellhinweis (Besteller):` | colspan 2 | |
| detailsHeaderDescription | text, colspan 3 (no label) | | |

Note: the delivery date/period is only shown when a `DeliveryID` exists (jrxml:1002-1006).

Comment block (jrxml:1035-1036): empty line, bold `Allgemeine Hinweise zur Rechnung:`, then
`comment + " " + additionalInformation` (the space only if comment exists), then, only inside this block,
an empty line + `detailsFooterDescription`. So the Details/FooterDescription is not printed at all when
there is neither a comment nor an AdditionalInformation (Q8). Line breaks inside the values: HTML markup
in Jasper most likely collapses them to spaces (not verified, compare with the reference).

### 2.4 Line item table (column header jrxml:1041-1232, detail jrxml:1233-1438, group jrxml:782-818)

Column boundaries from the vertical lines x = 0, 24, 225, 281, 337, 388, 444, 482 (+1 pt line width):

| Column | x range | Width | Header (8 pt bold, centred) | Value (8 pt, top) | jrxml |
|--------|---------|-------|-----------------------------|-------------------|-------|
| Pos | 0-24 | 24 | `Pos` | positionNumber, centred | 1105-1120, 1357-1366 |
| Beschreibung | 24-225 | 201 | `Beschreibung` | description block, left, x=27 | 1077-1092, 1285-1348 |
| Menge | 225-281 | 56 | `Menge` | quantity `#,##0.00`, right | 1150-1167, 1367-1376 |
| Einheit | 281-337 | 56 | `Einheit` | unit text, centred | 1187-1204, 1377-1386 |
| Preis | 337-388 | 51 | `Preis` (+ `\npro`) | unitPrice `#,##0.00` + `\n` + baseQuantity `#,##0.00`, right | 1176-1186, 1246-1258 |
| Betrag | 388-444 | 56 | `Betrag` | lineItemAmount `#,##0.00`, right | 1051-1068, 1274-1284 |
| USt. | 444-483 | 39 | `USt.` | `(code) ` + vatRate `#,##0.00`, right | 1213-1230, 1398-1406 |

Sum 24+201+56+56+51+56+39 = 483.

The detail band is not a simple grid: the lines at x=281 and x=482 run the full height, those at x=337,
388, 444 only 25 pt (jrxml:1259-1268, 1393-1397); a horizontal line at y=25 from x=282 to 482
(jrxml:1407-1412) separates the per-line surcharge list (x=286 y=26 w=193, jrxml:1413-1436) below; the
band is at least 41 pt high (also without surcharges). PLTable has no rowspan, so (Q9):

* Outer table `widths="24 201 56 202"`, `header-rows="1"`, borders per cell (1 pt, `theme.line`):
  every cell `border-left`, last cell also `border-right`, every row `border-bottom`, header row also
  `border-top`. ph-pdf-layout gives all cells of a row the row height (`AbstractPLHBox.java:457-470`),
  so the full-height vertical lines come out naturally.
* Column 4 holds a nested table `widths="56 51 56 39"`:
  * header: `Einheit | Preis | Betrag | USt.` with `border-left` on columns 2-4;
  * detail row 1: unit | price | amount | vat, `min-height="25"`, `border-left` on columns 2-4,
    `border-bottom` (= the line at y=25);
  * detail row 2 (only if `not empty (line.reductionsAndSurcharges)`): one cell `colspan="4"`,
    `padding-left="4"`, 8 pt, one text per surcharge (jrxml:1428-1432):
    `Abschlag|Zuschlag|Sonstige Steuer` + `: comment` + ` (taxID)` `\n` `Basis: ` base + 10 spaces +
    percentage + `%` + 10 spaces + `Betrag: ` amount, followed by an empty line.
* Detail row: `keep-together="100%"` (splitType Prevent), `min-height="41"` on the row cells (band
  height), padding top 1.
* Group header row (jrxml:785-816), before the lines of a group if `headerDescription ne null`: one cell
  `colspan="4"`, `min-height="16"`, `padding-left="8"`, 9 pt, `v-align="middle"`, left and right border,
  bottom border.
* Header row height 16; "Preis" header gets `\npro` if `anyBaseQuantity` (Q3).

Description cell content (jrxml:1294-1347), a function `lineDescription (line)` that returns the exact
string and is then trimmed (`trim`):

```
[ "Steuerkommentar: " taxComment "\n\n" ]
[ description "\n" ] [ "GTIN: " ...] [ "PZN: " ...] [ "Artikelnr. (R-Steller): " ...] [ "Artikelnr. (R-Empfänger): " ...]
[ "Seriennummer: " SN1 ] [ "Seriennummer: " SN2 ] [ "Charge: " CN1 ] [ "Charge: " CN2 ] [ "Alternative Menge: " ]
[ "Größe: " ] [ "Gewicht: " ] [ "Anzahl Versandeinheiten: " ] [ "Farbe: " ] [ "Skala 7: " ] [ "Skala 8: " ]   (each + "\n")
"\n"
[ "Liefernummer: " ] [ "Lieferdatum: " dd.MM.yyyy ] [ name ] [ poBox ] [ street ] [ zip town ] [ country ] [ address AI ]
[ "GLN: " ] [ "DUNS: " ] [ "Firmeneigene Kennung: " ] [ "Telefon: " ] [ "Email: " ] [ "Kontakt Anrede: " ]
[ "Kontakt Name: " ] [ "Kontakt Telefon: " ] [ "Kontakt Email: " ] [ contact AI ] [ delivery description ]   (each + "\n")
"\n"
[ "BestellNr. (R-Steller): " ] [ "Bestelldatum: " ] [ "Bestellposition: " ] [ description ]   (each + "\n")
"\n"
[ "BestellNr. (R-Empfänger): " ] [ "Bestelldatum: " ] [ "Bestellposition: " ] [ description ]   (each + "\n")
```

The unconditional `"\n"` separators produce several empty lines between groups when middle groups are
empty; reproducing the string 1:1 keeps that. Expression values keep their line breaks in `<text>`
(spec section 8, text normalisation).

### 2.5 Summary (jrxml:1517-2574), in this vertical order

Jasper y positions: elements with `positionType="Float"` move down when something above them grows;
an element suppressed by `printWhenExpression` without `isRemoveLineWhenBlank` leaves its empty space
(Q10). Amount column x=373 w=110 right aligned, label column x=1 w=280 right aligned, 9 pt; amounts
with currency are `currency + " " + formatNumber (x, '#,##0.00')`.

| # | Section | Jasper y / h | Condition | PLScript | jrxml |
|---|---------|--------------|-----------|----------|-------|
| 1 | "Warenwert" box: lines at x=0, 403, 482, y=0 and 16; label x=284 w=117 right; value x=404 w=76 right, **no currency** | 0 / 16 | always | table `widths="403 80"`, full grid 1 pt, `min-height="16"`, middle | 1519-1573 |
| 2 | Reductions/surcharges table: header `Zu-/Abschläge`, `Beschreibung`, `Basisbetrag`, `Prozentsatz`, `Betrag`, `USt.` (8 pt bold centred); rows: type text centred, `comment (taxID)` left, base, percentage (no `%`), amount (or computed), `(code) vatRate`, all right, 8 pt | 23 / 26 (header 13, rows 13), not Float | `not empty (reductionsAndSurcharges)` | `margin-top="7"`, table `widths="70 159 70 70 70 44" header-rows="1" grid="full"` 1 pt, cells `min-height="12"`, middle | 1810-2093 |
| 3 | `Rechnungssumme Netto (exkl. USt.)` / `currency taxablebeforediscount + sumsurcharge` | 49 / 25 | always | summary table row, middle | 1574-1603 |
| 4 | Tax rows: label = `comment + " "` or `zzgl. Umsatzsteuer ` (x=1 w=280), rate = `(code) ` + `formatNumber (rate, '0.00')` + `% ` (x=281 w=80, font size not set = 10 pt default, Q11), amount `currency amount` (x=371 w=110) | 74 / 17 each | per tax | rows of the summary table, top | 1604-1673 |
| 5 | `Summe Umsatzsteuer` / `currency sumvat` | 91 / 20 | always | middle | 1674-1707 |
| 6 | `Rechnungssumme Brutto (inkl. USt.)` / `currency totalGrossAmount` **bold** | 111 / 25 | always (value empty if null) | top | 1708-1741 |
| 7 | Below-the-line rows: `description (reason)` (x=1 w=360, right) / `currency amount` | 136 / 17 each | per item | row with colspan 2 for the text | 1742-1791 |
| 8 | `Rundungsbetrag` / `currency roundingAmount` | 153 / 20 | `roundingAmount ne null and roundingAmount ne 0`, removed when blank | top | 1792-1809 |
| 9 | `Bereits beglichener Betrag` / `currency prepaidAmount` | 173 / 20 | `prepaidAmount ne null` | middle | 2352-2370, 2407-2423 |
| 10 | `Offener Betrag` / `currency payableAmount` **bold** | 193 / 25 | `payableAmount ne null` | top | 2371-2406 |
| 11 | Related documents: title `Referenzierende Dokumente:` (8 pt bold, x=0 w=210 h=20); table header `Typ`, `Storno`, `Dokumentnummer`, `Dokumentdatum`, `Kommentar` (left); rows: translated documentType, `Ja`/`Nein`, number, date, comment (left, stretches); all 8 pt, centred except comment | 213 / 47 | `not empty (relatedDocuments)` | text + table `widths="70 51 99 85 178" header-rows="1" grid="full"`, `min-height="12"` | 2094-2351 |
| 12 | Payment text (9 pt, y+16 inside the frame), trimmed: payment comment; `Es ist keine Zahlung erforderlich.`; SEPA sentence `Der Betrag wird per SEPA-Lastschrift[ (type)] eingezogen.` + `Kontoinhaber: `, `IBAN: `, `BIC: `, `Creditor-ID: `, `Mandatsreferenz: `, `Einzugsdatum: ` (only if sepa IBAN, MandateReference or CreditorID); card sentence `Der Betrag wird von der Zahlungskarte <PAN>[ (holder)] abgebucht.`; `Zahlungsreferenz: ` | 260+16 / 30 | frame always printed | `<box margin-top="16"><text>` | 2424-2450 |
| 13 | Bank accounts, one block per account: empty line, `Name der Bank: `, `BLZ: `, `Kontoinhaber: `, `Kontonummer: `, `IBAN: `, `BIC: ` | 260+46 / 23 each | per account | `<for-each>` of `<text>` | 2451-2502 |
| 14 | Payment conditions: empty line, comment, `Fälligkeitsdatum: `, `Mindestbetrag der Überweisung: currency amount`, if discounts: empty line + ` Zu den folgenden Zahlungszielen werden entsprechende Konditionen gewährt:` (leading space); then per discount: `\nZahlungsziel: `, `\nBasisbetrag: `, `\nRabatt: x%`, `\nRabattbetrag: `, `\ncomment` | 329 / 60 | `paymentConditions ne null` | `<text>` + `<for-each>` | 2504-2572 |

Summary table for rows 3-10: `widths="281 92 110"`; label in column 1 (right aligned), tax rate in
column 2 (right, `padding-right="12"` to end at x=361), amount in column 3 (right, `padding-right="2"`);
below-the-line text uses `colspan="2"` with `padding-right="12"`. No grid. Row heights via
`min-height`.

The amounts in the summary and the tax rows are not bold except rows 6 and 10. The "Warenwert" value is
not prefixed by the currency (jrxml:1553).

## 3. Literal texts and formats

### 3.1 German labels (become the `labels` param; key proposal in brackets)

Title and parties: `Rechnungskopie` [title] 841; `Rechnungssteller:` [biller] 856; `Rechnungsempfänger:`
[recipient] 890; `Lieferadresse:` [deliveryAddress] 927; `Besteller:` [orderingParty] 959; `FBNR: `
866/900/969; `DVR: ` 867/901/970; `GLN: ` 868/902/937/971/1324; `DUNS: ` 869/903/938/972/1325;
`Firmeneigene Kennung: ` 870/904/939/973/1326; `Telefon: ` 871/905/940/974/1327; `Email: `
872/906/941/975/1328; `USt.-ID: ` 873/907/976; `Kontakt Anrede: ` 874/908/943/977/1329; `Kontakt Name: `
875/909/944/978/1330; `Kontakt Telefon: ` 876/910/945/979/1331; `Kontakt Email: ` 877/911/946/980/1332;
`Kennung beim Rechnungsempfänger: ` 879; `Kennung beim Rechnungssteller: ` 913/982;
`Einkaufsorganisation: ` 914; `Suborganisation: ` 915; `Lieferhinweis: ` 942.

Info block: `Währung:` 1000; `Rechnungsnummer:` 1001; `Vom: ` 1001/1007/1010/1014; `Liefernummer:` 1002;
`Am: ` 1003; `Von: ` 1004; `Bis:` 1004 (preceded by 4 spaces, no trailing space);
`Bestellnummer (R-Steller):` 1007; `Bestellhinweis (R-Steller):` 1008; `Bestellnummer (R-Empfänger):` 1009;
`Bestellhinweis (R-Empfänger):` 1012; `Bestellnummer (Besteller):` 1013; `Bestellhinweis (Besteller):`
1016; `Allgemeine Hinweise zur Rechnung:` 1035.

Line table: `Pos` 1120; `Beschreibung` 1091 (also 2091); `Menge` 1166; `Einheit` 1203; `Preis` 1184;
`pro` 1185; `Betrag` 1067 (also 1881); `USt.` 1229 (also 2068); `Steuerkommentar: ` 1295; `GTIN: ` 1297;
`PZN: ` 1298; `Artikelnr. (R-Steller): ` 1299; `Artikelnr. (R-Empfänger): ` 1300; `Seriennummer: `
1301-1302; `Charge: ` 1303-1304; `Alternative Menge: ` 1305; `Größe: ` 1306; `Gewicht: ` 1307;
`Anzahl Versandeinheiten: ` 1308; `Farbe: ` 1309; `Skala 7: ` 1310; `Skala 8: ` 1311; `Liefernummer: ` 1314;
`Lieferdatum: ` 1315; `BestellNr. (R-Steller): ` 1337; `Bestelldatum: ` 1338/1344; `Bestellposition: `
1339/1345; `BestellNr. (R-Empfänger): ` 1343; `Abschlag` / `Zuschlag` / `Sonstige Steuer` 1428 (also
2035); `Basis: ` 1429; `Betrag: ` 1431 (with 10 leading spaces).

Footer: `Seite ` 1449; ` von ` 1459; `Zahlen mit Code` 1494; `Überweisung an:` 1507; `Kontoinhaber:` 1508;
`IBAN:` 1509; `BIC:` 1510; `Währung:` 1511; `Betrag:` 1512; `Zahlungsreferenz:` 1513.

Summary: `Warenwert` 1543; `Zu-/Abschläge` 1831; `Basisbetrag` 1848; `Prozentsatz` 1865;
`Rechnungssumme Netto (exkl. USt.)` 1587; `zzgl. Umsatzsteuer ` 1661; `Summe Umsatzsteuer` 1706;
`Rechnungssumme Brutto (inkl. USt.)` 1724; `Rundungsbetrag` 1799; `Bereits beglichener Betrag` 2369;
`Offener Betrag` 2388; `Referenzierende Dokumente:` 2322; `Typ` 2114; `Storno` 2340; `Dokumentnummer`
2304; `Dokumentdatum` 2130; `Kommentar` 2282; `Ja` / `Nein` 2218.

Payment: `Es ist keine Zahlung erforderlich.` 2438; `Der Betrag wird per SEPA-Lastschrift` 2440;
` eingezogen.` 2440; `Kontoinhaber: ` 2441/2495; `IBAN: ` 2442/2497; `BIC: ` 2443/2498; `Creditor-ID: `
2444; `Mandatsreferenz: ` 2445; `Einzugsdatum: ` 2446; `Der Betrag wird von der Zahlungskarte ` 2448;
` abgebucht.` 2448; `Zahlungsreferenz: ` 2449; `Name der Bank: ` 2493; `BLZ: ` 2494; `Kontonummer: `
2496; `Fälligkeitsdatum: ` 2521; `Mindestbetrag der Überweisung: ` 2522;
` Zu den folgenden Zahlungszielen werden entsprechende Konditionen gewährt:` 2523; `Zahlungsziel: ` 2563;
`Basisbetrag: ` 2564; `Rabatt: ` 2565; `Rabattbetrag: ` 2566.

Units (`units` param, from `ebinterface-rendering/src/main/resources/Messages_de.properties`): C62
`Stk. (Stück)`, DAY `Tage`, HAR `ha`, HUR `Std.`, KGM `kg`, KG `kg`, KTM `km`, KWH `kWh`, LTR `l`, MIN
`Min.`, MMK `mm2`, MMT `mm`, MTK `m2`, MTQ `m3`, MTR `m`, NAR `Anzahl`, NPR `Anz. Paare`, PAC `Packung`,
PCE `Stück`, SET `Satz`, TNE `t`, WEE `Wo.`, HOURS `Stunden`; also INVOICE `Rechnung`, ORDER `Bestellung`
(document types). Script lookup: `default (units[upper (code)], upper (code))`.

### 3.2 Number and date formats

| Jasper | Script | Used at (jrxml) |
|--------|--------|-----------------|
| `String.format (Locale.GERMAN, "%,1.2f", x)` | `formatNumber (x, formats.amount)` with `'#,##0.00'`, locale `de` | 1256-1257, 1375, 1405, 1429-1431, 1512, 1553, 1602, 1654, 1688, 1740, 1787, 1808, 2001, 2012, 2024, 2047, 2405, 2422, 2522, 2564-2566 |
| `String.format (Locale.GERMAN, "%1.2f", x)` (no grouping) | `formatNumber (x, formats.plain)` with `'0.00'` | 1669 (tax rate) |
| `pattern="###,###,##0.00"` on a Float field (DecimalFormat, German) | `'#,##0.00'` | 1274-1283 (line amount) |
| `String.format (Locale.ROOT, "%.2f", x)` | Java (EPC payload) | 1481 |
| `new SimpleDateFormat ("dd.MM.yyyy")` | `formatDate (x, formats.date)` with `'dd.MM.yyyy'` | 1001, 1003, 1004, 1007, 1010, 1014, 1315, 1338, 1344, 2229, 2446, 2521, 2563 |
| Page `"Seite " + PAGE_NUMBER`, `" von " + PAGE_NUMBER` (evaluationTime Report) | `${total-page-number}`, `${total-page-count}` with `replace-placeholders="true"` | 1449, 1459 |

Percentages are plain numbers followed by `%` without space (1430, 2565), `% ` in the tax rows (1669), and
without `%` in the line VAT (1405), the reduction percentage (2001) and the reduction VAT (2024).
Rounding: Jasper formats `Float` values half up from their binary value; the script formats `BigDecimal`
half up. Quantity and unit price are `Decimal4Type` in ebInterface 6.1 but are shown with 2 decimals
(Q13).

## 4. Test strategy

### 4.1 Input samples

There is **no** ebInterface 6.1 sample in `ebinterface-rendering` (only 4.1, 4.3, 5.0 in
`src/test/resources/xml/`) or in `ebinterface-web`; the data adapter of the template
(`data_adapter\ebinterface_6p1_sample.xml`, jrxml:9) does not exist. Usable 6.1 samples in sibling repos:

| File | Covers |
|------|--------|
| `git-austriapro/ebinterface-standards/schemas/ebInterface6p1/samples/ebinterface_6p1_sample_ecosio.xml` | 2 ItemLists with HeaderDescription (+ ItemList FooterDescription), line Reduction/Surcharge, OtherVATableTax, OtherTax, CancelledOriginalDocument + RelatedDocument, BeneficiaryAccount, PaymentReference, 2 Discounts, MinimumPayment, OrderingParty, BaseQuantity, PrepaidAmount, line order references, many AdditionalInformation |
| `.../ebinterface_6p1_sample_dokumentation.xml` | 2 ItemLists, document Reduction + Surcharge + OtherVATableTax, OtherTax, related documents, RoundingAmount, PrepaidAmount, Discount, AccountingArea, SubOrganizationID |
| `.../ebinterface_6p1_sample_more_consistent.xml` | like dokumentation + BeneficiaryAccount + PaymentReference (QR footer) |
| `.../ebinterface_6p1_sample_ph1.xml` | small: 1 line, BelowTheLineItem, BeneficiaryAccount, BaseQuantity |
| `git-austriapro/ebinterface-ubl-mapping/src/test/resources/external/ebinterface/ebi61/ebinterface_6p1 SEPA Direct Debit.xml` | SEPADirectDebit, BelowTheLineItem |
| `git-austriapro/ebinterface-xrechnung-mapping/src/test/resources/external/ebinterface/ebi61/ebinterface_6p1_sample_ph2-below-the-line.xml` | BelowTheLineItem variant |

(`..._ecosio_invalid.xml` is schema invalid - skip. Copies also exist in
`git/ph-ebinterface/src/test/resources/external/ebinterface/v61/`.) Missing coverage: PaymentCard,
NoPayment, Delivery Period, many line items (page breaks, repeated header, footer on several pages) -
create 2-3 synthetic samples (Q14). Logo: `ebinterface-rendering/src/test/resources/logos/logo.jpg`.

### 4.2 Jasper reference PDFs

In `ebinterface-rendering` (JDK 21: `j21 && mvn test -Dtest=...`), a local, not committed test like
`RenderEbInterfaceTest`:

```java
final byte [] aPDF = new BaseRenderer ().renderReport (
    Files.readAllBytes (Path.of ("../ebinterface-web/ebinterface-web/src/main/resources/reports/ebInterface_6p1.jrxml")),
    Files.readAllBytes (Path.of ("../ebinterface-standards/schemas/ebInterface6p1/samples/ebinterface_6p1_sample_ecosio.xml")),
    ClassLoader.getSystemResourceAsStream ("logos/logo.jpg"));   // and once with null, like ebinterface-web
```

`renderReport (byte[], byte[], InputStream)` compiles the JRXML (`BaseRenderer.java:47-53`); the module
already has the Open Sans font extension, the Saxon XPath executer, zxing for the QR component and the ICC
profile for PDF/A-1a. Render each sample with and without logo and keep the PDFs next to the new outputs.

### 4.3 Comparison

Automatic:

* **Text content and order**: extract both PDFs with PDFBox `PDFTextStripper` (`setSortByPosition
  (true)`), normalise whitespace, compare per page region (title area, line table, summary, footer) as
  ordered token lists. Expected, whitelisted differences: tab-stop text vs. table cells (token order within
  a line stays the same), the "Zahlen mit Code" position, page break positions, gaps (Q10).
* **All values present**: for each sample, assert that every formatted amount, date and identifier from the
  data map occurs in the ph-pdf-layout text (catches lost conditions).
* **QR code**: render the footer of page 1 of both PDFs to an image (PDFBox `PDFRenderer`, 300 dpi),
  decode with zxing, compare the payload strings exactly.
* **Totals**: Netto/Summe USt computed with BigDecimal vs. Jasper Float - compare numerically with a
  tolerance of 0.01 and list any difference.
* **Regression** after acceptance: pixel comparison against the accepted ph-pdf-layout PDFs with the
  existing `PLScriptTestComparer` pattern (as for `en16931`).

Visual (manual): render every page of both PDFs to PNG at the same resolution and produce side-by-side /
overlay images; check column lines, row heights, the nested price/surcharge area, group header rows, the
summary alignment, the footer on every page, the logo `contain` fit (wide and tall logos), PDF/A-3a
validation (veraPDF) of the new output. Pixel-exact equality with Jasper is not a goal (different text
engines).

## 5. Work breakdown

| # | Step | Estimate |
|---|------|----------|
| 1 | Java converter ebInterface 6.1 -> Map (data model section 1, merging of ItemLists, null for empty values, first-only semantics) incl. unit tests | 1.5-2 d |
| 2 | EPC payload + zxing QR (ECC M) -> PNG data URL, test payload against the Jasper string | 0.5 d |
| 3 | Jasper reference harness + collect/create samples (4.1, 4.2) | 0.5 d |
| 4 | Script skeleton: params (labels, units, documentTypes, formats), font family, page set, footer with page counter, QR block | 0.5-1 d |
| 5 | Title area: party macro and line functions, logo/title column, info table, comment block | 1 d |
| 6 | Line item table: outer/nested tables, borders, group rows, description function, line surcharges, keep-together | 1-1.5 d |
| 7 | Summary: Warenwert, reductions table, totals table, taxes, BTL, rounding/prepaid/payable, related documents | 1 d |
| 8 | Payment text, bank accounts, payment conditions | 0.5 d |
| 9 | Comparison tooling (text diff, value presence, QR decode, PNG side by side) | 1 d |
| 10 | Iterations on differences with all samples, multi-page cases | 1-2 d |
| 11 | Integration in the caller (PDF/A-3a, tagging roles, metadata), docs, release notes | 0.5 d |
| | **Total** | **~9-11 person days** |

## 6. Risks

* **No rowspan in PLTable**: the nested table in column 4 is the workaround; a table inside a table
  cell and its border/height behaviour must be verified with a small prototype first (step 6), also
  across page breaks (rows are kept together, so a split only happens for rows higher than a page).
* **Group header orphans**: Jasper does not keep the group header with the first line either; acceptable,
  but a header row at the page end may look worse with repeated table headers.
* **Float vs. BigDecimal**: amounts above ~10^7 or computed values (percentage x base / 100) can differ in
  the last digit from today's PDF - an improvement, but it shows up in comparisons.
* **Font metrics**: Open Sans via ph-fonts vs. the Jasper font extension (same family, possibly other
  font file version) - line breaks can differ.
* **Jasper HTML markup** (party and comment blocks): newline handling inside values and the trailing
  `&#160;` line are inferred, not verified - compare with the reference.
* **Layout gaps** of suppressed Jasper elements (Q10) and the biller/logo overlap (Q7): deliberate
  deviations must be accepted by the user.
* **Expression limits**: long invoices are far below the default limits of section 11 of the spec.

## 7. Open questions

* **Q1** Page height 852 (as in the JRXML) or A4 842? 852 looks like a typo but changes the page breaks.
* **Q2** Position of the horizontal "Zahlen mit Code": below the QR frame (footer grows ~11 pt) or left of
  it (transfer block narrower)?
* **Q3** "Preis / pro" header: Jasper decides per page from the current record; PLTable repeats an
  identical header. Use "any line has a BaseQuantity" for the whole table?
* **Q4** Only the first `Description` of a line (and first Phone/Email) is shown today. Keep, or join all?
* **Q5** `/Invoice/AdditionalInformation`: only the first one, without its `@Key`. Keep or show all as
  "Key: value" like the party blocks?
* **Q6** Document types of related documents: only INVOICE and ORDER are translated, all others print as
  upper-case code (e.g. `CREDITMEMO`). Keep, or add German names for the 8 ebInterface 6.1 types?
* **Q7** Biller block: keep the Jasper width 482 (may overlap logo/title) or limit it to the left 298 pt?
* **Q8** Details/FooterDescription is only printed inside the comment block, i.e. never without Comment or
  AdditionalInformation. Keep or always print it?
* **Q9** Accept the nested-table structure for the price/amount/VAT area and the per-line surcharges
  (visually equal to Jasper)?
* **Q10** Reproduce the empty gaps of suppressed summary elements (no reductions: 32 pt gap; no prepaid
  amount: 20 pt; no related documents: 47 pt) or collapse them?
* **Q11** Tax rate column in the tax rows uses the default 10 pt (no font size at jrxml:1667) while its
  neighbours use 9 pt - keep or use 9 pt?
* **Q12** Empty XML elements: Jasper prints "Label: " with an empty value; the converter would drop them.
  OK?
* **Q13** Quantity and unit price are shown with 2 decimals although 6.1 allows 4 - keep?
* **Q14** Where do the converter, the script and the tests live (ebinterface-rendering, ebinterface-web,
  or ph-pdf-layout test resources like en16931), and should the converter use the ph-ebinterface JAXB
  classes or a DOM? PDF metadata: keep author "Mustermann GmbH" (`BaseRenderer.java:42`) or use the
  biller name?
