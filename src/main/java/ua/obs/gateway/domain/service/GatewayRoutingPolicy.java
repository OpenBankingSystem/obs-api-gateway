package ua.obs.gateway.domain.service;

import java.util.List;
import java.util.Objects;
import ua.obs.gateway.domain.model.BackendService;
import ua.obs.gateway.domain.model.GatewayAudience;
import ua.obs.gateway.domain.model.GatewayRoute;
import ua.obs.gateway.domain.model.RouteTransport;

/** Owns the publication allowlist and the separation of client and backoffice audiences. */
public final class GatewayRoutingPolicy {
    public static final GatewayRoute CLIENT_JWKS = http("client-jwks", BackendService.AUTH,
            "/.well-known/jwks.json", "/api/auth/jwks");
    public static final GatewayRoute STORED_CARD_METADATA = http("stored-card-metadata", BackendService.CARDS,
            "/api/v1/stored-cards", "/api/v1/stored-cards/{token}");
    private static final List<GatewayRoute> CLIENT_ROUTES = List.of(
            CLIENT_JWKS,
            http("auth", BackendService.AUTH, "/api/auth", "/api/auth/**"),
            http("profile", BackendService.PROFILE, "/api/web/v1/users/me", "/api/web/v1/users/me/**",
                    "/api/mobile/v1/users/me", "/api/mobile/v1/users/me/**"),
            http("corporate", BackendService.CORPORATE, "/api/web/v1/corporate/current", "/api/web/v1/corporate/current/**",
                    "/api/mobile/v1/corporate/current", "/api/mobile/v1/corporate/current/**"),
            http("account-opening", BackendService.ONBOARDING,
                    "/api/public/v1/account-opening", "/api/public/v1/account-opening/**"),
            http("account", BackendService.ACCOUNT, "/api/v1/accounts", "/api/v1/accounts/**",
                    "/api/v1/account-policy", "/api/v1/account-policy/**"),
            http("cards", BackendService.CARDS, "/api/v1/cards", "/api/v1/cards/issue",
                    "/api/v1/cards/{cardId}", "/api/v1/cards/{cardId}/commands",
                    "/api/v1/cards/{cardId}/commands/{commandId}"),
            STORED_CARD_METADATA,
            http("payment", BackendService.PAYMENT, "/api/v1/payments", "/api/v1/payments/**"),
            http("statement", BackendService.STATEMENT, "/api/v1/statements/accounts/{accountId}/statement",
                    "/api/v1/statements/accounts/{accountId}/statement/operations",
                    "/api/v1/statements/accounts/{accountId}/statement.csv",
                    "/api/v1/statements/companies/summary", "/api/v1/statements/companies/operations"),
            http("currency-exchange", BackendService.CURRENCY_EXCHANGE, "/api/v1/currency-exchange/rates",
                    "/api/v1/currency-exchange/quote", "/api/v1/currency-exchange/grounds",
                    "/api/v1/currency-exchange/orders", "/api/v1/currency-exchange/orders/**"),
            http("deposit", BackendService.DEPOSIT, "/api/v1/deposits", "/api/v1/deposits/**"),
            http("budget", BackendService.BUDGET, "/api/v1/budgets/**"),
            http("acquiring", BackendService.ACQUIRING, "/api/v1/acquiring/**"),
            // Called by the servers of the company's shops with their own keys, not by corporate users.
            http("acquiring-merchant", BackendService.ACQUIRING, "/api/merchant/v1/payments", "/api/merchant/v1/payments/{paymentId}", "/api/merchant/v1/customers/{customerId}/cards", "/api/merchant/v1/customers/{customerId}/cards/{cardId}"),
            http("template", BackendService.TEMPLATE, "/api/v1/templates", "/api/v1/templates/**"),
            http("payroll", BackendService.PAYROLL, "/api/v1/payroll/projects", "/api/v1/payroll/projects/{projectId}",
                    "/api/v1/payroll/projects/{projectId}/employees", "/api/v1/payroll/projects/{projectId}/employees/**",
                    "/api/v1/payroll/projects/{projectId}/time-entries", "/api/v1/payroll/projects/{projectId}/time-entries/**",
                    "/api/v1/payroll/projects/{projectId}/reports", "/api/v1/payroll/projects/{projectId}/reports/**",
                    "/api/v1/payroll/projects/{projectId}/runs", "/api/v1/payroll/projects/{projectId}/runs/**",
                    "/api/v1/payroll/projects/{projectId}/documents", "/api/v1/payroll/projects/{projectId}/documents/**"),
            http("loan", BackendService.LOAN, "/api/v1/loans", "/api/v1/loans/**"),
            http("esign", BackendService.ESIGN, "/api/v1/esign", "/api/v1/esign/**"),
            http("signature-matrix", BackendService.SIGNATURE_MATRIX,
                    "/api/web/v1/signature-matrices/current", "/api/web/v1/signature-matrices/current/**",
                    "/api/mobile/v1/signature-matrices/current", "/api/mobile/v1/signature-matrices/current/**"),
            http("ticket", BackendService.TICKET, "/api/client/v1/tickets", "/api/client/v1/tickets/**",
                    "/api/v1/ticket-topics", "/api/v1/ticket-types"),
            http("realtime", BackendService.REALTIME, "/api/client/v1/realtime", "/api/client/v1/realtime/**"),
            new GatewayRoute("realtime-websocket", BackendService.REALTIME, List.of("/ws"), RouteTransport.WEBSOCKET)
    );

    private static final List<GatewayRoute> BACKOFFICE_ROUTES = List.of(
            http("backoffice-auth", BackendService.BACKOFFICE_AUTH, "/api/auth", "/api/auth/**",
                    "/api/admin/employees", "/api/admin/employees/**", "/login",
                    "/oauth2/authorization/**", "/login/oauth2/code/**"),
            http("backoffice", BackendService.BACKOFFICE, "/api/backoffice/v1", "/api/backoffice/v1/**")
    );

    public List<GatewayRoute> routesFor(GatewayAudience audience) {
        Objects.requireNonNull(audience, "Gateway audience is required");
        return switch (audience) {
            case CLIENT -> CLIENT_ROUTES;
            case BACKOFFICE -> BACKOFFICE_ROUTES;
        };
    }

    private static GatewayRoute http(String id, BackendService service, String... paths) {
        return new GatewayRoute(id, service, List.of(paths), RouteTransport.HTTP);
    }
}
