### On Quarkus, a key below `vanillabp` which nobody reads ends the start

A key nobody reads ends the start, on both platforms. On Quarkus it did not. The deployment module had
an empty build-time mapping with the prefix `vanillabp`. Where a build-time mapping and a run-time
mapping share a prefix, Quarkus ignores every key below it which no mapping knows. So a typo only
logged "Unrecognized configuration key".

**The build-time mapping is gone.** The adapter has no build-time keys. Its run-time mapping
`VanillaBpPeaProperties` and the mapping of the platform together know every key which somebody
reads. Any other key ends the start with the message of SmallRye, which names the key. No deployment
module of this repository may bring such a mapping back.

**The removed key keeps its own message.** `VanillaBpPeaProperties` still knows `fetch-variables`, so
the start ends with the message of this adapter and not with the one of SmallRye (decision 19).

**The platform has to leave the static-init configuration alone.** That configuration knows only the
mappings a bean injects, so the keys of the platform look unknown there. The platform does that since
its version 2.0.1.

**`PeaIntegrationProcessor` is public.** Without the mapping, the deployment module had no public
class, and Javadoc refuses to document such a module. Maven Central wants the documentation of every
jar. Quarkus does not care whether a processor is public.

The tests are `PeaTypoInTheAdapterSectionEndsTheStartTest`,
`PeaTypoInATaskSectionEndsTheStartTest` and `PeaTypoInAKeyOfThePlatformEndsTheStartTest`.
