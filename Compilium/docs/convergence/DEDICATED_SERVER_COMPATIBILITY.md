# Dedicated-server compatibility

## Physical and logical boundaries

Common mod construction is separated from GUI, renderer, LWJGL, key mappings, CAIE and client configuration registration. The Compilium and renderer entry points defer client initialization via DistExecutor. Embeddium mixin selection returns immediately on the dedicated physical side. Native Compilium mixins remain in the client config list. Integrated ImmediatelyFast mixins are client-only, while common FerriteCore and ModernFix mixins target state and registry classes used on either physical distribution. A single-player physical client runs both logical sides, so common transformations also apply to its logical integrated server.

References: [Forge 1.20.1 sides](https://docs.minecraftforge.net/en/1.20.1/concepts/sides/) and [Forge 1.20.1 lifecycle](https://docs.minecraftforge.net/en/1.20.1/concepts/lifecycle/).

| Entry path | Offline evidence | Remaining verification |
|---|---|---|
| Compilium | Explicit common class with no client-event signatures. Class-linkage fixture denied client package access | Constructor execution under genuine dedicated Dist and mod lifecycle |
| Renderer compatibility mod | RendererMod loads common compatibility extension and uses deferred static client initialization. Renderer plugin skips loading on dedicated side | Forge mod construction and classloading on server-stripped distribution |
| Rubidium compatibility stub | Existing compatibility ID, display test registration, common class fixture | Duplicate ID rejection with actual standalone |
| Upstream policy | Server denies IF and client-only FC/MF groups; tests cover standalone and per-group policy | Actual Mixin plugin selection and transformations in server bootstrap |
| Access transformer/service | Existing renderer resource inspected; new upstream subset adds no AT or service | Server loader behavior for client-only AT targets and existing service provider |

Forge and Minecraft dependency side metadata is BOTH for Compilium. All three mod IDs use explicit display-test registration (NONE in metadata) so compatibility is based on local optimizations with no new mandatory synchronized data or protocol. The unchanged Embeddium/Rubidium compatibility IDs reflect the embedded renderer; the three integrated optimization projects have no simulated mod IDs.

| Deployment | Intended behavior | Evidence |
|---|---|---|
| Compilium client, ordinary server | Client features | Offline policy and code inspection; connect test pending |
| Ordinary client, Compilium dedicated server | Common features | Offline gate; login and server startup pending |
| Both installed | Client and common features on appropriate processes | Offline gate; login pending |
| Single-player | Client and common features, including integrated-server logical code | Manual world validation pending |

The isolated linkage test resolves declared methods, fields and constructors of six selected common entry classes under an explicit class loader that rejects client/LWJGL packages. This verifies declared-member linkage and static class initialization within that fixture. It does not prove server-only classpath completeness, actual Forge constructor behavior, access-transformer behavior, runtime plugin order or world correctness.

No real Minecraft server was launched. See MANUAL_SERVER_TEST_PLAN.md.
