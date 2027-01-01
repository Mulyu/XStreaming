package com.xstreaming.e2e

/**
 * Stub sets for the services the app talks to at startup. Each answers the
 * same URLs the real clients call (catalog/XcloudCatalogClient.kt,
 * platform/update/AppUpdater.kt); the bodies are small fixtures under
 * src/test/resources/fixtures in the real response shapes.
 */

/** The regional xCloud host [FakeAuthRepository]'s token points at; the catalog stub answers it. */
const val XCLOUD_STUB_HOST = "xcloud.stub.test"

/** The xCloud library: two titles from Game Pass's v3 product data. */
fun StubNetwork.stubXcloudCatalog(host: String = XCLOUD_STUB_HOST) {
    stubFixture(host, "/v2/titles", "xcloud_titles.json", method = "GET")
    stubFixture("catalog.gamepass.com", "/v3/products", "gamepass_products.json", method = "POST")
    // The "Leaving soon" collection: some days it is empty, and the app must cope.
    stub("catalog.gamepass.com", "/sigls/v2", "[]", method = "GET")
    stubFixture("cdn.jsdelivr.net", "/gh/Geocld/XStreaming@main/titles.json", "official_titles.json", method = "GET")
    stubFixture("displaycatalog.mp.microsoft.com", "/v7.0/products", "display_catalog_products.json", method = "GET")
}

/** The updater's release check: no releases, so no update prompt. */
fun StubNetwork.stubNoAppUpdate() {
    stubFixture("api.github.com", "/repos/Mulyu/XStreaming/releases", "github_releases.json", method = "GET")
}

/** The Charts tab's Xbox ranking (chart/XboxBrowse.kt): the two stub titles, by product id. */
fun StubNetwork.stubXboxChart() {
    stubFixture("emerald.xboxservices.com", "/xboxcomfd/browse", "xbox_browse.json", method = "POST")
}

/**
 * The Microsoft Store details of the stub racer (description, three screenshots, features, release
 * date, age rating) for the title detail screen. Answers the same DisplayCatalog URL the price
 * sweep uses, so register it after [stubXcloudCatalog] (the newest stub wins).
 */
fun StubNetwork.stubTitleDetails() {
    stubFixture("displaycatalog.mp.microsoft.com", "/v7.0/products", "display_catalog_details.json", method = "GET")
}

/** Screenshots and covers from the Microsoft image service: an empty body, so they stay placeholders. */
fun StubNetwork.stubStoreImages() {
    stub("store-images.s-microsoft.com", "/", "", method = "GET", prefix = true, contentType = "image/jpeg")
}

/** Everything the app asks for while it is open on any tab with the stub catalog. */
fun StubNetwork.stubEverything() {
    stubXcloudCatalog()
    stubNoAppUpdate()
    stubXboxChart()
}
