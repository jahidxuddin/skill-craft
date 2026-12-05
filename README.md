# SkillCraft

SkillCraft ist ein erweiterbarer, Java-basierter KI-Agent. Er verbindet ein Sprachmodell über eine OpenAI-kompatible Chat-API mit Werkzeugen, die als Java-Plugins eingebunden werden. Kann ein vorhandenes Werkzeug eine ausführbare Anfrage nicht bearbeiten, kann SkillCraft zur Laufzeit ein neues Plugin erzeugen, prüfen, kompilieren und registrieren.

Das Projekt ist ein experimenteller Prototyp für die Kombination aus KI-Agent, Plugin-System und Just-in-time-Synthese von Werkzeugen. Es eignet sich zum Erkunden und Erweitern dieser Ansätze.

## Funktionen

- **Werkzeuge als Plugins:** Plugins stellen Namen, Beschreibungen und JSON-kompatible Parameterschemata bereit. Das Sprachmodell kann sie passend zu einer Anfrage aufrufen.
- **Automatische Skill-Erzeugung:** Fehlt ein Werkzeug für eine ausführbare Aufgabe, kann ein Sprachmodell eine allgemeine Java-Implementierung des Plugin-Interfaces erzeugen.
- **Prüfung und Kompilierung zur Laufzeit:** Der generierte Quellcode wird statisch geprüft, im Speicher kompiliert und auf ein gültiges Parameterschema kontrolliert.
- **Wiederverwendbare Plugin-JARs:** Erfolgreich erzeugte Plugins werden im Verzeichnis `plugins/` abgelegt und beim nächsten Programmstart wieder geladen.
- **Begrenzte Ausführungszeit:** Plugins werden auf virtuellen Threads mit einem konfigurierten Zeitlimit ausgeführt (derzeit zehn Sekunden).
- **OpenAI-kompatible API:** Die LLM-Anbindung verwendet das Chat-Completions-Format und überträgt vorhandene Werkzeuge als Tool-Schemas.

## So funktioniert es

1. Beim Start lädt SkillCraft Plugin-JARs aus `plugins/`.
2. Der Agent übergibt die verfügbaren Werkzeuge zusammen mit der Anfrage an das Sprachmodell.
3. Das Modell beantwortet die Anfrage direkt oder wählt ein Werkzeug aus, das der Agent ausführt.
4. Erkennt der Agent eine ausführbare Aufgabe ohne passendes Werkzeug, bittet er das Modell um ein neues `SkillPlugin`.
5. SkillCraft prüft und kompiliert den Java-Code. Bei Fehlern kann das Modell den Code innerhalb von bis zu drei Versuchen korrigieren.
6. Das erfolgreiche Plugin wird als JAR gespeichert, registriert und kann bereits für die ursprüngliche Anfrage verwendet werden.

## Projektstruktur

```text
src/main/java/de/ju/skillcraft/
├── Main.java                    # Konsoleneinstieg und Grundkonfiguration
├── core/                        # Agent, LLM-Client, Plugin-Registry, Ausführung
├── jit/                         # Skill-Erzeugung, Prüfung, Compiler und JAR-Paketierung
└── plugin/                      # Plugin-Schnittstelle
src/test/java/                   # JUnit-Tests
plugins/                         # Plugin-JARs; wird bei Bedarf angelegt
```

## Voraussetzungen

- JDK 21 (der Quellcode nutzt Java-21-Funktionen und kompiliert mit `--release 21`)
- Eine erreichbare Chat-Completions-API, die das OpenAI-kompatible Format unterstützt
- Für die Standardeinstellung: [Ollama](https://ollama.com/) mit dem Modell `qwen2.5-coder:14b`

## Starten

Die aktuelle Konfiguration befindet sich in `src/main/java/de/ju/skillcraft/Main.java`. Dort sind derzeit folgende Werte fest eingetragen:

| Einstellung | Standardwert |
| --- | --- |
| API-Endpunkt | `http://localhost:11434/v1/chat/completions` |
| API-Schlüssel | `ollama` |
| Modell | `qwen2.5-coder:14b` |

Starte Ollama und stelle sicher, dass das Modell lokal verfügbar ist. Öffne anschließend das Projekt als Gradle-Projekt in einer IDE, wähle JDK 21 als Projekt-JDK und starte `de.ju.skillcraft.Main`. Das Programm nimmt Anfragen in der Konsole entgegen; `exit` beendet es.

Der Gradle-Wrapper kann zum Kompilieren und für die Tests verwendet werden:

```powershell
.\gradlew.bat classes
.\gradlew.bat test
```

Unter Linux und macOS:

```bash
./gradlew classes
./gradlew test
```

Wenn du einen anderen LLM-Anbieter verwenden möchtest, passe Endpunkt, API-Schlüssel und Modell in `Main.java` an. Die Werte werden im aktuellen Stand noch nicht über Umgebungsvariablen oder eine Konfigurationsdatei eingelesen.

## Plugins erweitern

Ein Plugin implementiert `de.ju.skillcraft.plugin.SkillPlugin` und stellt vier Dinge bereit: einen eindeutigen Namen, eine Beschreibung, ein Parameterschema und die Ausführungsmethode.

```java
public interface SkillPlugin {
    String getName();
    String getDescription();
    Map<String, Object> getParameterSchema();
    Map<String, Object> execute(Map<String, Object> args);
}
```

Für ein manuell erstelltes Plugin muss die JAR außerdem den Service-Provider-Eintrag `META-INF/services/de.ju.skillcraft.plugin.SkillPlugin` enthalten. Dieser nennt die vollständig qualifizierten Klassennamen der Plugin-Implementierungen. Lege die JAR in `plugins/`; SkillCraft lädt sie beim nächsten Start.

## Sicherheit und Grenzen

Der AST-Validator blockiert bestimmte Imports, Typen und Methodenaufrufe im generierten Quellcode. Das ist eine statische Schutzmaßnahme, aber **keine isolierte JVM-Sandbox**: Plugins laufen im selben Prozess wie SkillCraft. Auch der Executor begrenzt primär die Laufzeit und bietet keine vollständige Isolation für nicht vertrauenswürdigen Code. Verwende den Prototyp daher nicht zum Ausführen beliebiger fremder Plugins oder generierten Codes in einer produktiven Umgebung.

## Beiträge willkommen

Beiträge sind herzlich willkommen – zum Beispiel neue Plugins, Verbesserungen an der Agentenlogik, robustere Prüfungen, bessere Konfigurierbarkeit, Dokumentation oder Tests. Du kannst einen Fehler melden, eine Idee zur Diskussion stellen oder direkt einen Pull Request vorbereiten.

Ein guter Ablauf für Änderungen:

1. Eröffne bei größeren Änderungen zunächst ein Issue, damit wir den Ansatz abstimmen können.
2. Erstelle einen Branch für deine Änderung und halte den Umfang möglichst klar abgegrenzt.
3. Ergänze oder aktualisiere passende Tests unter `src/test/java/` und passe die Dokumentation an, wenn sich Verhalten oder Einrichtung ändern.
4. Führe `./gradlew test` (Windows: `.\gradlew.bat test`) aus und beschreibe im Pull Request kurz die Änderung sowie die durchgeführten Prüfungen.

Auch kleinere Korrekturen und Fragen sind willkommen. Vielen Dank an alle, die SkillCraft ausprobieren und weiterentwickeln!
