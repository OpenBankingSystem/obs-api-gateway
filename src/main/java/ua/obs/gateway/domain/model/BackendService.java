package ua.obs.gateway.domain.model;

/** Service identities belonging to the gateway's published API contracts. */
public enum BackendService {
    AUTH("auth"),
    PROFILE("profile"),
    CORPORATE("corporate"),
    ONBOARDING("onboarding"),
    ACCOUNT("account"),
    LOAN("loan"),
    CARDS("cards"),
    PAYROLL("payroll"),
    PAYMENT("payment"),
    STATEMENT("statement"),
    CURRENCY_EXCHANGE("currency-exchange"),
    DEPOSIT("deposit"),
    BUDGET("budget"),
    ACQUIRING("acquiring"),
    TEMPLATE("template"),
    ESIGN("esign"),
    SIGNATURE_MATRIX("signature-matrix"),
    TICKET("ticket"),
    REALTIME("realtime"),
    BACKOFFICE_AUTH("backoffice-auth"),
    BACKOFFICE("backoffice");

    private final String key;

    BackendService(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }
}
