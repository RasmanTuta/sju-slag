# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Om prosjektet

Kotlin-varianten av «Sju slag», et hackathon-startrepo. Et multi-agent-«verksted» (Anthropic Java SDK) som leser møtereferater, saker og leveranseplaner og lager én forberedelsesside før et kundemøte: bakgrunn, åpne punkter, lovet mot levert og forslag til agenda. Søsterimplementasjonene i `../node`, `../python`, `../java` og `../go` bruker de samme navnene og de samme dataene, så hold navn og oppførsel i takt med dem. Se `../README.md` for oppgaveteksten.

All kode, kommentarer, prompter og feilmeldinger er på norsk, med norske tegn i identifikatorer (`kjør`, `verktøy`, `nivå`). Følg det.

## Kommandoer

Kjøres fra `kotlin/`. Krever JDK 21+ (`build.gradle.kts` stopper med feil ellers).

```bash
./gradlew sjekk                          # ett kort kall: virker nøkkelen og modellen?
./gradlew run                            # kjører eksempeloppgaven (Glitreheim)
./gradlew run --args="Møte med Fjellbekk kommune ..."   # egen oppgave
./gradlew build
```

Det finnes ingen tester. Gradle-loggnivået er `quiet` (`gradle.properties`), så bare programmets utskrift vises.

Miljø: `.env` ligger i roten av repoet (`../.env`, se `../.env.example`), ikke i `kotlin/`. `Miljo.kt` leser den selv og finner roten ved å gå oppover til en mappe med `data/`. Variabler: `ANTHROPIC_API_KEY` (påkrevd), `MODELL` (standard `claude-sonnet-5-5`), `MAX_ITERASJONER` (standard 10, per agent), `ANTHROPIC_BASE_URL`, `VERKSTED_LOGG=0` for å slå av hendelsesloggen. `.env` committes aldri.

## Arkitektur

Alt ligger i `src/main/kotlin/nisseverksted/`.

- **Agentløkken (`Agent.kt`)**: `kjørAgent(oppsett, oppgave)` spør modellen, kjører verktøyene den ber om, sender resultatene tilbake i én melding og gjentar til `end_turn`, `refusal`, `max_tokens` eller `MAX_ITERASJONER`. Returnerer `Svar(tekst, stoppet, runder)`. Dybde (verksmester = 0, nisser = 1, maks `MAX_DYBDE = 2`) og forelder holdes i `InheritableThreadLocal`, som styrer innrykk/farge i loggen. Tokenforbruk summeres i `forbruk` og skrives ut til slutt.
- **Verktøy (`Verktoy.kt`)**: `Verktoy(navn, beskrivelse, skjema, kjør)`. Skjemaet er JSON Schema som tekst og valideres ved oppstart. `kjør = null` betyr stub, og stubber sendes ikke til modellen. `kjør` returnerer `String` eller noe som serialiseres til JSON; en exception sendes tilbake til modellen som `is_error`, så feilmeldinger bør liste gyldige verdier slik at modellen kan prøve igjen. Argumenter leses via `Inndata` (`tekst`, `tall`, `hent`), alt nullable.
- **Nisser (`Nisse.kt`, `Oppsett.kt`)**: en nisse er en agent (`Oppsett(navn, ikon, system, verktøy)`) pakket som et verktøy med `nisse(verktøynavn, beskrivelse, oppsett)`. Verksmesteren sender ett `oppdrag`-argument og får tekst tilbake; nissen kjører sin egen `kjørAgent` imens. `system = null` gjør nissen til stub. Nissen ser bare oppdraget, ikke verksmesterens kontekst.
- **Verkstedet (`Verksted.kt`)**: definerer `verksmester` og nissene med system-prompter, og `eksempelOppgave`. Nye nisser legges til her og registreres i `verksmester.verktøy` via `nisse("spor_<navn>", ...)`.
- **Dataverktøyene (`Verktoyene.kt`)**: leser `../data/` (`referater/*.md` med frontmatter, `saker.json`, `leveranseplan.json`). Kundefilter matcher del av navnet (`forKunde`), og uten kunde returneres alle kundene.
- **Hendelser (`Hendelser.kt`)**: skriver hver hendelse fra siste kjøring til `../logg/verksted.js` som `verksted({...});`-linjer. Typer: `start`, `tenker`, `verktoy`, `oppdrag`, `svar`, `ferdig`. Formatet deles med de andre språkene og leses av verkstedvisningen.
- `Main.kt` er inngangen for `run`, `Sjekk.kt` for `sjekk`. `Json.kt` er en liten JSON-hjelper.

## Status i startrepoet

Ferdig: `verksmesteren`, `historikknissen`, `les_referater`, `sok_i_referater`. Stubber med TODO: `saksnissen` (mangler system-prompt), `hent_saker` og `les_leveranseplan` (mangler `kjør`). Leveransenissen og advokatnissen finnes ikke ennå.

## Oppgaven (Gave III «Sju slag», javaBin julehackaton 17.12.2026)

Fra infosiden (https://javabin-julehackaton.pages.dev/info/, passordbeskyttet). Hacking 18:05–20:30, demovideo (maks 5 min) innen 21:00.

Regler som gjelder alle gavene:
- Minst to agenter som samarbeider: hver med egen jobb, egen system-prompt og egen løkke, og minst én overlevering. Én prompt med flere roller teller ikke.
- Bruk dataene i `../data/`. Dere kan utvide dem, men ikke erstatte dem. Fellene i dataene er en del av oppgaven («det nyeste notatet slår det eldste»).
- Verktøynavn i ASCII (`spor_...`). API-et svarer 400 på æ/ø/å i verktøynavn.
- Må fungere for alle tre kundene (Glitreheim Fjernvarme, Fjellbekk kommune, Kveitevik Sjømat), ikke bare eksempelet.

Nivåer:
1. **Grunnmuren**: input er kundens navn og møtets tema. Historikknissen leser referatene, saksnissen henter sakene (`hent_saker`), hver med sin egen kilde. Verksmesteren setter sammen én side med bakgrunn, åpne punkter og forslag til agenda.
2. **Verkstedet**: leveransenissen leser leveranseplanen (`les_leveranseplan`). Lovet mot levert: verksmesteren stiller hvert løfte i referatene opp mot det sakene og planen viser (referatet sier «levert», saken står åpen: det skal stå på siden). Når nissene er uenige, sender verksmesteren et nytt, mer presist oppdrag til den som kan avgjøre det, i stedet for å velge én i stillhet. Verkstedet sier «vet ikke» når dataene ikke holder.
3. **Mesterverkstedet** (bonus): nissene jobber samtidig, og verksmesteren venter på den tregeste. Advokatnissen (djevelens advokat) skriver de tre vanskeligste spørsmålene kunden kan stille. Kildehenvisning på hver påstand.

Vurdering: fungerende demo (⭐⭐⭐), samarbeid mellom agentene med synlige overleveringer (⭐⭐⭐), fellene funnet og «vet ikke» der dataene ikke holder (⭐⭐), wow-faktor (⭐).
