// Ground-truth terms for the eval documents in eval/cases/*.txt, written by hand from each document.
// independent-apr.mjs computes the expected APR and extra cost from these with its own code
// (not the Java engine), so the Java tests check one implementation against another.

const C = (name, category, amount, percentOfPrincipal, timing, gstExtra, disclosedInKfs) =>
    ({ name, category, amount, percentOfPrincipal, timing, gstExtra, disclosedInKfs, sourceQuote: '' });

const base = {
    lenderName: '', productType: 'PERSONAL_LOAN', digitalLending: false, principal: 0, statedRatePercent: 0,
    ratePeriod: 'ANNUAL', interestMethod: 'REDUCING_BALANCE', rateType: 'FIXED', tenureMonths: 0, statedEmi: 0,
    statedAprPresent: false, statedAprPercent: 0, kfsPresent: true, coolingOffPresent: false, coolingOffDays: 0,
    foreclosureChargePercent: 0, foreclosureGstExtra: false, foreclosureLockInMonths: 0, penaltyClause: '',
    penalInterestCapitalised: false, zeroCostEmiClaim: false, charges: [],
};

export const cases = [
    {
        id: '01-quickrupee-digital-personal-loan',
        expectedFindings: ['APR_UNDERSTATED', 'CHARGE_OUTSIDE_KFS', 'COOLING_OFF_MISSING', 'PENAL_INTEREST', 'INSURANCE_FINANCED'],
        terms: {
            ...base, lenderName: 'Vistara Credit Pvt Ltd (via QuickRupee app)', digitalLending: true, principal: 200000,
            statedRatePercent: 15, tenureMonths: 24, statedAprPresent: true, statedAprPercent: 18.1,
            foreclosureChargePercent: 5, foreclosureGstExtra: true, foreclosureLockInMonths: 6,
            penalInterestCapitalised: true,
            charges: [
                C('Processing fee', 'PROCESSING_FEE', 0, 3, 'UPFRONT_DEDUCTED', true, true),
                C('Loan Protection Plan', 'INSURANCE', 9500, 0, 'UPFRONT_FINANCED', false, false),
                C('Cheque/NACH bounce charge', 'LATE_PAYMENT', 750, 0, 'CONTINGENT', false, true),
            ],
        },
    },
    {
        id: '02-sahyadri-bank-personal-loan',
        expectedFindings: [],
        statedAprIsCorrect: true,
        terms: {
            ...base, lenderName: 'Sahyadri Co-operative Bank', principal: 500000, statedRatePercent: 11.25, tenureMonths: 36,
            statedAprPresent: true, foreclosureChargePercent: 2, foreclosureGstExtra: true, foreclosureLockInMonths: 12,
            charges: [
                C('Processing fee (inclusive of GST)', 'PROCESSING_FEE', 2500, 0, 'UPFRONT_DEDUCTED', false, true),
                C('Penal charge per missed EMI', 'LATE_PAYMENT', 500, 0, 'CONTINGENT', false, true),
            ],
        },
    },
    {
        id: '03-griha-floating-home-loan',
        expectedFindings: ['FORECLOSURE_ON_FLOATING'],
        statedAprIsCorrect: true,
        terms: {
            ...base, lenderName: 'Griha Niwas Housing Finance Ltd', productType: 'HOME_LOAN', principal: 4000000,
            statedRatePercent: 8.6, rateType: 'FLOATING', tenureMonths: 240, statedAprPresent: true,
            foreclosureChargePercent: 2, foreclosureGstExtra: false,
            charges: [
                C('Processing fee', 'PROCESSING_FEE', 0, 0.5, 'UPFRONT_DEDUCTED', true, true),
                C('Legal and technical valuation charges', 'DOCUMENTATION', 7500, 0, 'UPFRONT_PAID', false, true),
            ],
        },
    },
    {
        id: '04-shopkart-no-cost-emi',
        expectedFindings: ['KFS_MISSING', 'ZERO_COST_NOT_ZERO'],
        terms: {
            ...base, lenderName: 'Arjun Consumer Finance Ltd (ShopKart No Cost EMI)', productType: 'CONSUMER_DURABLE_LOAN',
            principal: 45000, statedRatePercent: 0, tenureMonths: 9, kfsPresent: false, zeroCostEmiClaim: true,
            charges: [C('Processing fee', 'PROCESSING_FEE', 1999, 0, 'UPFRONT_PAID', true, false)],
        },
    },
    {
        id: '05-nova-platinum-credit-card',
        expectedFindings: ['CARD_REVOLVING_RATE'],
        terms: {
            ...base, lenderName: 'Nova Bank', productType: 'CREDIT_CARD', statedRatePercent: 3.75, ratePeriod: 'MONTHLY',
            kfsPresent: false,
            charges: [
                C('Joining fee', 'ANNUAL_FEE', 1499, 0, 'UPFRONT_PAID', true, false),
                C('Annual fee', 'ANNUAL_FEE', 1499, 0, 'ANNUAL', true, false),
                C('Late payment charge (statement balance above Rs 10,000)', 'LATE_PAYMENT', 1300, 0, 'CONTINGENT', true, false),
            ],
        },
    },
    {
        id: '06-paisaturant-short-digital-loan',
        expectedFindings: ['APR_UNDERSTATED', 'CHARGE_OUTSIDE_KFS', 'COOLING_OFF_TOO_SHORT', 'LSP_FEE_ON_BORROWER'],
        terms: {
            ...base, lenderName: 'Meridian Fincap Ltd (via PaisaTurant app)', digitalLending: true, principal: 15000,
            statedRatePercent: 26, tenureMonths: 3, statedAprPresent: true, statedAprPercent: 31,
            coolingOffPresent: true, coolingOffDays: 1,
            charges: [
                C('Platform fee', 'PLATFORM_OR_CONVENIENCE_FEE', 600, 0, 'UPFRONT_DEDUCTED', true, true),
                C('Convenience fee', 'PLATFORM_OR_CONVENIENCE_FEE', 49, 0, 'MONTHLY', false, false),
            ],
        },
    },
    {
        id: '07-vahan-two-wheeler-flat-rate',
        expectedFindings: ['APR_NOT_STATED'],
        terms: {
            ...base, lenderName: 'Vahan Auto Finance Ltd', productType: 'VEHICLE_LOAN', principal: 90000,
            statedRatePercent: 9.5, interestMethod: 'FLAT', tenureMonths: 24, statedEmi: 4462.5, foreclosureLockInMonths: 6,
            charges: [C('Documentation charges', 'DOCUMENTATION', 1500, 0, 'UPFRONT_DEDUCTED', true, true)],
        },
    },
    {
        id: '08-unnati-topup-emi-mismatch',
        expectedFindings: ['APR_UNDERSTATED', 'EMI_MISMATCH'],
        terms: {
            ...base, lenderName: 'Unnati Finserv Ltd', principal: 300000, statedRatePercent: 13, tenureMonths: 36,
            statedEmi: 10350, statedAprPresent: true, statedAprPercent: 13,
            foreclosureChargePercent: 3, foreclosureGstExtra: true, foreclosureLockInMonths: 12,
        },
    },
    {
        id: '09-kaveri-personal-loan-with-insurance',
        expectedFindings: ['INSURANCE_FINANCED'],
        statedAprIsCorrect: true,
        terms: {
            ...base, lenderName: 'Kaveri Capital Ltd', principal: 300000, statedRatePercent: 14, tenureMonths: 24,
            statedAprPresent: true, foreclosureChargePercent: 4, foreclosureGstExtra: true, foreclosureLockInMonths: 12,
            charges: [
                C('Processing fee', 'PROCESSING_FEE', 0, 2, 'UPFRONT_DEDUCTED', true, true),
                C('Group credit life insurance premium', 'INSURANCE', 12000, 0, 'UPFRONT_FINANCED', false, true),
            ],
        },
    },
    {
        id: '10-dhanlaxmi-durable-loan-annual-fee',
        expectedFindings: ['APR_UNDERSTATED', 'CHARGE_OUTSIDE_KFS'],
        terms: {
            ...base, lenderName: 'Dhanlaxmi Retail Finance Ltd', productType: 'CONSUMER_DURABLE_LOAN', principal: 60000,
            statedRatePercent: 16, tenureMonths: 12, statedAprPresent: true, statedAprPercent: 16,
            charges: [
                C('Processing fee (incl. GST)', 'PROCESSING_FEE', 999, 0, 'UPFRONT_DEDUCTED', false, true),
                C('EMI card annual fee (incl. GST)', 'ANNUAL_FEE', 530, 0, 'ANNUAL', false, false),
            ],
        },
    },
];
