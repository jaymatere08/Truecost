package com.truecost.guard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PiiMaskerTest {

    private final PiiMasker masker = new PiiMasker();

    @Test
    void masksIdentifiersButKeepsLoanNumbers() {
        String doc = """
                Borrower Name: Mr. Rahul Kumar Sharma
                PAN: ABCDE1234F   Aadhaar: 2345 6789 0123
                Address: 12, MG Road, Pune 411001
                Date of Birth: 14/08/1992
                Mobile: +91 98765 43210   Email: rahul.sharma@example.com
                Loan Account No: PL2024000123456
                Disbursement to A/c No. 123456789012, IFSC HDFC0001234
                Card number 4111 1111 1111 1111
                Loan amount: Rs. 3,00,000 at 14% p.a. for 24 months. Processing fee 2% + GST.
                Mr. Sharma agrees to repay the EMI of Rs. 14,404.
                """;
        PiiMasker.MaskResult r = masker.mask(doc);
        String t = r.text();

        assertThat(t).doesNotContain("Rahul", "Sharma", "ABCDE1234F", "2345 6789 0123", "MG Road", "14/08/1992",
                "98765 43210", "rahul.sharma@example.com", "PL2024000123456", "123456789012", "HDFC0001234",
                "4111 1111 1111 1111");
        // the numbers the calculators need must survive
        assertThat(t).contains("3,00,000", "14% p.a.", "24 months", "2% + GST", "14,404");
        assertThat(r.counts()).containsKeys("name", "pan", "aadhaar", "address", "email", "phone", "ifsc");
    }

    @Test
    void masksEveryNameAndIdInTheEvalDocuments() throws java.io.IOException {
        java.util.List<String> secrets = java.util.List.of("Aniket", "Deshmukh", "BQXPD4471K", "98201 55437",
                "501004412398", "Kavita", "Kulkarni", "Karve Nagar", "Farhan", "Sana", "4821 7730 1192", "03/11/1988",
                "Ritika", "9876501234", "Vikram", "5241 8810 2290 4416", "Suraj", "CKLPP9921M", "7038812290", "Deepak",
                "Gandhi Chowk", "Meena", "meena.r@example.com", "Harish", "AJRPG1180D", "091200118742", "Joseph",
                "9447021185", "QR-PL-2026-0098812", "GNHL/2026/0451187", "VAF-TW-77120", "UF00912877");
        StringBuilder all = new StringBuilder();
        for (var c : com.truecost.eval.EvalCase.all()) {
            all.append(masker.mask(c.documentText()).text()).append('\n');
        }
        assertThat(all.toString()).doesNotContain(secrets.toArray(String[]::new));
        assertThat(all.toString()).contains("Rs. 2,00,000", "Rs. 40,00,000", "3.75% per month", "Rs. 10,350");
    }

    @Test
    void leavesCleanTextAlone() {
        String text = "Processing fee: 1.5% of loan amount plus GST. Tenure 36 months. Interest 10.99% p.a. fixed.";
        assertThat(masker.mask(text).text()).isEqualTo(text);
    }
}
