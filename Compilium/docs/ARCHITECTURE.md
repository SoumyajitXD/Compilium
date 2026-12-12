# Architecture

`Compilium` is loader-neutral only where that naturally follows from pure code. The current build contains bounded diagnostics and benchmark support; `client` and `config` contain Forge-facing bootstrap. No multi-loader framework is introduced.

The common Forge entrypoint contains no Minecraft client types. It registers only a client config and uses `DistExecutor` to load `CompiliumClient` on the physical client. `CompiliumClient` owns client event subscriptions.

A Fabric port could reuse pure frame statistics, while replacing loader lifecycle/configuration. No renderer policy or compatibility registry is retained until profiling proves a concrete target.
