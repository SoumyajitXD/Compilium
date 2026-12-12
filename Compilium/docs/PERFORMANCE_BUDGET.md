# Performance budget

Compilium must not manufacture its own frame-time problem. Its bootstrap performs mod discovery once; steady-state diagnostics use one `System.nanoTime` call and bounded primitive storage per rendered frame only while the master switch is enabled. No per-frame registry scan, reflection, logging, collection construction, configuration rebuild, network call, or telemetry is permitted.

Every future module needs a measured benefit greater than its instrumentation and management cost in the target scenario. Expensive optional maintenance must have a fixed per-frame budget, be render-thread safe, and remain independently disableable when invasive.
