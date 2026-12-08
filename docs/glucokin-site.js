"use strict";

const normalize = (value) => value.toLocaleLowerCase("pl")
  .normalize("NFD").replace(/\p{Diacritic}/gu, "").replaceAll("ł", "l").trim();

const settings = [
  ["Wygląd i wyświetlanie", "Motyw, czcionka, język, jednostki, pulpit, wykresy, widżety, Live Update i nakładki.", "pulpit"],
  ["Alarmy i głos", "Progi glukozy, utrata sygnału, wyciszenie i odczytywanie głosowe.", "alarmy"],
  ["Sensory i urządzenia", "Bluetooth, automatyczne łączenie, glukometry, NovoPen przez NFC i zegarki.", "czujniki"],
  ["Glukoza i obliczenia", "Kalibracja, Wygładzanie danych, Symulacja predykcyjna i Zachowuj wyświetlone wartości.", "odczyty"],
  ["Dziennik", "Baza żywności, biblioteka insulin, szybkie dodawanie, aktywność z Health Connect i terapie AAPS.", "dziennik"],
  ["Połączenia i udostępnianie", "Nightscout, LibreView, kopia lustrzana, serwer sieciowy, Health Connect i miejsca docelowe API.", "integracje"],
  ["Dane i kopie zapasowe", "Automatyczne kopie, import CSV i eksport ustawień, historii lub kalibracji.", "dane"],
  ["Aplikacja i diagnostyka", "Kontrola systemu, Debug Logs, aktualizacje, tryb ograniczony i restart aplikacji.", "dane"],
  ["Reset i usuwanie danych", "Wyczyść historię odczytów lub dziennika albo przywróć ustawienia fabryczne.", "dane"]
];

const views = {
  stats: ["Statystyki", `
    <div class="reading"><strong>91%</strong><span>czasu w zakresie</span></div>
    <div class="mini-grid" style="margin-top:.65rem"><div><span>Średnia</span><strong>124</strong></div><div><span>Mediana</span><strong>118</strong></div><div><span>Odchylenie std.</span><strong>22</strong></div><div><span>GMI</span><strong>6,3%</strong></div></div>
    <details class="demo-row"><summary>Eksportuj raport AGP</summary><p>W aplikacji wybierzesz okres, zakres raportu, styl i format papieru.</p><a href="przewodnik.html#raporty">Zobacz ustawienia raportu</a></details>`],
  journal: ["Dziennik", `
    <div class="mini-grid"><div><span>Wpisy dziś</span><strong>3</strong></div><div><span>Typy wpisów</span><strong>3</strong></div></div>
    <div class="demo-row"><strong>Posiłek</strong><small>12:30 · wpis przykładowy</small></div>
    <div class="demo-row"><strong>Spacer</strong><small>14:20 · aktywność</small></div>
    <div class="demo-row"><strong>Notatka</strong><small>16:00 · wpis własny</small></div>
    <p><a href="przewodnik.html#dziennik">Jak skonfigurować dziennik</a></p>`],
  sensor: ["Czujniki", `
    <div class="demo-row"><strong>FreeStyle Libre 2 · Główny</strong><small>Połączono · Bluetooth LE</small></div>
    <div class="reading" style="margin-block:.6rem"><strong>112</strong><span>mg/dL</span><b aria-label="Trend stabilny">→</b></div>
    <div class="demo-row"><strong>Pozostało 9 dni</strong><small>Przewidywany koniec pracy czujnika</small></div>
    <details class="demo-row"><summary>Dziennik połączenia</summary><p>Przykład: połączono z sensorem i odebrano odczyt.</p><a href="przewodnik.html#czujniki">Połączenie i przełączanie</a></details>`],
  settings: ["Ustawienia", `
    <label for="demo-search">Szukaj w ustawieniach</label>
    <input type="search" id="demo-search" placeholder="np. Bluetooth lub widżety">
    <div class="demo-setting-list">
      ${settings.map(([title, description, anchor]) => `<details class="demo-row" data-setting><summary>${title}</summary><div><p>${description}</p><a href="przewodnik.html#${anchor}">Przeczytaj w przewodniku</a></div></details>`).join("")}
    </div>
    <p class="demo-empty" hidden>Brak pasujących ustawień.</p>`],
  wear: ["Wear OS", `
    <div class="watch-readout"><small>18:00</small><strong>112 →</strong><small>mg/dL</small></div>
    <details class="demo-row"><summary>Wybierz źródło danych</summary><p>Zegarek może odbierać odczyty z telefonu lub odczytywać bezpośrednio ze zgodnego sensora.</p><a href="przewodnik.html#wear-os">Konfiguracja Wear OS</a></details>`]
};

const demo = document.querySelector(".demo");
if (demo) {
  const view = demo.querySelector("#demo-view");
  const home = view.innerHTML;
  const title = demo.querySelector("#demo-title");
  const buttons = [...demo.querySelectorAll("[data-screen]")];
  const status = demo.querySelector("#demo-status");

  function drawChart() {
    const canvas = view.querySelector("canvas");
    if (!canvas) return;
    const context = canvas.getContext("2d");
    if (!context) return;
    const points = [0.64, 0.62, 0.69, 0.64, 0.51, 0.45, 0.48, 0.36, 0.28, 0.36, 0.48, 0.63, 0.61, 0.56, 0.6];
    context.clearRect(0, 0, canvas.width, canvas.height);
    context.beginPath();
    points.forEach((value, index) => {
      const x = 10 + index * (canvas.width - 20) / (points.length - 1);
      const y = value * canvas.height;
      if (index === 0) context.moveTo(x, y);
      else {
        const previousX = 10 + (index - 1) * (canvas.width - 20) / (points.length - 1);
        const midX = (previousX + x) / 2;
        context.bezierCurveTo(midX, points[index - 1] * canvas.height, midX, y, x, y);
      }
    });
    context.lineWidth = 5;
    context.strokeStyle = "#b7f4df";
    context.stroke();
  }

  function show(button) {
    const name = button.dataset.screen;
    const [label, markup] = name === "home" ? ["Główna", home] : views[name];
    buttons.forEach((candidate) => candidate.setAttribute("aria-pressed", String(candidate === button)));
    title.textContent = label;
    view.innerHTML = markup;
    status.textContent = "Podgląd: " + label;
    if (name === "home") drawChart();
    if (name === "settings") {
      const search = view.querySelector("#demo-search");
      const items = [...view.querySelectorAll("[data-setting]")];
      search.addEventListener("input", () => {
        const query = normalize(search.value);
        items.forEach((item, index) => {
          item.hidden = !normalize(settings[index].join(" ")).includes(query);
        });
        view.querySelector(".demo-empty").hidden = items.some((item) => !item.hidden);
      });
    }
  }

  buttons.forEach((button) => button.addEventListener("click", () => show(button)));
  drawChart();
}

const filter = document.querySelector("#guide-search");
if (filter) {
  const sections = [...document.querySelectorAll(".guide article > section")];
  const entries = sections.map((section) => ({ section, text: normalize(section.textContent) }));
  const status = document.querySelector("#guide-results");
  const links = [...document.querySelectorAll(".guide nav a")];
  function updateGuide() {
    const query = normalize(filter.value);
    let count = 0;
    entries.forEach(({section, text}) => {
      section.hidden = !query.split(/\s+/).every((term) => text.includes(term));
      if (!section.hidden) count++;
    });
    links.forEach((link) => {
      const section = document.getElementById(link.hash.slice(1));
      if (section) link.parentElement.hidden = section.hidden;
    });
    status.textContent = query ? "Pasujące sekcje: " + count : "Możesz szukać nazw ustawień, np. kalibracja, LibreView lub kopie.";
  }
  filter.closest(".guide-filter").hidden = false;
  filter.addEventListener("input", updateGuide);
  window.addEventListener("hashchange", () => {
    const target = document.getElementById(window.location.hash.slice(1));
    if (target?.hidden) {
      filter.value = "";
      updateGuide();
      target.scrollIntoView();
    }
  });
  updateGuide();
}
