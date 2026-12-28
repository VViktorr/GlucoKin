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
  const names = {home:"Główna", stats:"Statystyki", journal:"Dziennik", sensor:"Czujniki", settings:"Ustawienia", wear:"Wear OS"};
  let screen = "home", phoneScreen = "home", hours = 6, days = 14, paused = false, mmol = false;
  const entries = ["Spacer", "Posiłek"];
  const series = Array.from({length: 90 * 24 + 1}, (_, i) =>
    Math.round(132 + 39 * Math.sin(i * .83) + 32 * Math.cos(i * .31) + 13 * Math.sin(i * 1.7)));
  const last = series.at(-1);
  const number = n => mmol ? (n / 18).toLocaleString("pl",{minimumFractionDigits:1, maximumFractionDigits:1}) : String(n);
  const arrow = last > series.at(-2) ? "↗" : last < series.at(-2) ? "↘" : "→";
  const unit = () => mmol ? "mmol/L" : "mg/dL";
  const line = (left,right) => '<div class="sim-line"><span>'+left+'</span><strong>'+right+'</strong></div>';
  const tile = (key,value) => '<div><small>'+key+'</small>'+value+'</div>';
  const action = (id,label) => '<button class="sim-action" data-act="'+id+'">'+label+'</button>';
  function choices(key, values, active, suffix) {
    return '<div class="sim-options">'+values.map(v => '<button data-'+key+'="'+v+'" aria-pressed="'+(v===active)+'">'+v+suffix+'</button>').join("")+'</div>';
  }
  function chart() {
    const data = series.slice(-(hours + 1));
    const x = i => 34 + i * 276 / hours;
    const y = n => 156 - (n - 40) * .67;
    const time = offset => ((18-offset)%24+24)%24 + ":00";
    const ticks = [70,120,180,240].map(n => '<path d="M32 '+y(n)+'H310" stroke="#394046"/><text x="1" y="'+(y(n)+3)+'">'+number(n)+'</text>').join("");
    return '<div class="sim-card"><svg class="sim-chart" viewBox="0 0 320 178" role="img" aria-label="Przykładowy wykres glukozy, ostatnie '+hours+' godz., '+unit()+'"><g fill="#c1cbd2" font-size="9"><rect x="32" y="'+y(180)+'" width="278" height="'+(y(70)-y(180))+'" fill="#193c26"/>'+ticks+
      '<polyline fill="none" stroke="#cfdfd2" stroke-width="2.7" stroke-linejoin="round" points="'+data.map((v,i)=>x(i)+","+y(v)).join(" ")+'"/><text x="32" y="171">'+time(hours)+'</text><text x="282" y="171">18:00</text></g></svg>'+choices("hours",[1,3,6,12,24,72],hours," h")+'</div>';
  }
  function stats() {
    const data = series.slice(-days*24);
    const pct = count => (100*count/data.length).toLocaleString("pl",{maximumFractionDigits:1})+"%";
    const high = data.filter(v=>v>180).length, low=data.filter(v=>v<70).length;
    return choices("days",[1,7,14,30,90],days,"D")+'<div class="sim-card">'+line("Powyżej zakresu",pct(high))+line("W zakresie",pct(data.length-high-low))+line("Poniżej zakresu",pct(low))+'</div><div class="sim-pair">'+tile("Średnia",number(Math.round(data.reduce((a,b)=>a+b)/data.length)))+tile("Mediana",number(data.slice().sort((a,b)=>a-b)[Math.floor(data.length/2)]))+'</div><details class="sim-card"><summary>Eksportuj raport AGP</summary><p>Okres raportu: '+days+' dni.</p><a href="przewodnik.html#raporty">Ustawienia raportu PDF</a></details>';
  }
  function render(resetScroll = false) {
    demo.querySelector("#demo-title").textContent = screen==="home" ? "" : names[screen];
    demo.querySelector("#demo-status").textContent = names[screen];
    demo.querySelectorAll("[data-screen]").forEach(b=>b.setAttribute("aria-pressed",String(b.dataset.screen===screen)));
    demo.querySelectorAll("[data-mode]").forEach(b=>b.setAttribute("aria-pressed",String(b.dataset.mode===(screen==="wear"?"wear":"phone"))));
    demo.querySelector(".demo-nav").hidden = screen==="wear";
    const reading = paused ? "—" : number(last);
    const signal = paused ? "Wstrzymano" : "Połączono · −66 dBm";
    switch(screen) {
      case "home":
        view.innerHTML='<button class="sim-sensor" data-act="sensor">Libre 2 · DEMO<br>6 / 15 dni · '+signal+'</button><div class="sim-reading">'+reading+'<small>'+unit()+'</small><b>'+(paused?"":arrow)+'</b></div>'+chart()+'<div class="sim-pair">'+tile("TIR · dziś",Math.round(100*series.slice(-19).filter(v=>v>=70 && v<=180).length/19)+"%")+tile("Mediana · dziś",number(series.slice(-19).sort((a,b)=>a-b)[9]))+'</div><details class="sim-card"><summary>Historia odczytów</summary>'+series.slice(-5).reverse().map((n,i)=>line((18-i)+":00",number(n))).join("")+'</details>'; break;
      case "stats": view.innerHTML=stats();break;
      case "journal":
        view.innerHTML='<div class="sim-pair">'+tile("Jedzenie",entries.filter(v=>v==="Posiłek").length+" wpisów")+tile("Aktywność",entries.filter(v=>v==="Spacer").length+" wpisów")+'</div>'+chart()+'<details class="sim-card"><summary>＋ Dodaj wpis</summary><div class="sim-options">'+action("meal","Posiłek")+action("walk","Spacer")+'</div></details><div class="sim-card">'+entries.map(v=>line(v,"Dziś")).join("")+'</div>';break;
      case "sensor":
        view.innerHTML='<div class="sim-card">'+line("LIBRE 2 · DEMO",action("pause",paused?"Wznów":"Wstrzymaj"))+line(reading+" "+unit(),signal)+line("Pozostało","9 dni")+ '<details><summary>Szczegóły czujnika</summary><p>FreeStyle Libre 2 Gen1 · Bluetooth LE</p></details></div><details class="sim-card"><summary>Dziennik połączenia</summary><p>'+ (paused?"Odbiór wstrzymany w podglądzie.":"18:00 · Odebrano przykładowy odczyt.")+'</p></details>';break;
      case "settings":
        view.innerHTML=views.settings[1];
        view.querySelector("[data-setting] > div").insertAdjacentHTML("afterbegin",'<label>Jednostka glukozy <select data-unit><option>mg/dL</option><option>mmol/L</option></select></label>');
        view.querySelector("[data-unit]").selectedIndex=Number(mmol);break;
      case "wear":
        view.innerHTML=views.wear[1];view.querySelector(".watch-readout strong").textContent=reading+(paused?"":" "+arrow);view.querySelector(".watch-readout small:last-child").textContent=unit();break;
    }
    if(resetScroll) demo.querySelector(".device-screen").scrollTop=0;
  }
  demo.addEventListener("click",event=>{
    const button=event.target.closest("button");
    if(!button) return;
    const {screen:next,mode,hours:h,days:d,act}=button.dataset;
    if(next || mode || act==="sensor") {
      screen=next || (act==="sensor"?"sensor":mode==="wear"?"wear":phoneScreen);
      if(screen!=="wear") phoneScreen=screen;
      render(true);return;
    }
    if(h) hours=Number(h);
    else if(d) days=Number(d);
    else if(act==="pause") paused=!paused;
    else if(act==="meal" || act==="walk") entries.unshift(act==="meal"?"Posiłek":"Spacer");
    else return;
    render();
    const target=h?'[data-hours="'+h+'"]':d?'[data-days="'+d+'"]':act==="pause"?'[data-act="pause"]':"details summary";
    view.querySelector(target)?.focus({preventScroll:true});
  });
  view.addEventListener("input",event=>{
    if(event.target.matches("[data-unit]")) mmol=event.target.selectedIndex===1;
    if(event.target.id!=="demo-search") return;
    const items=[...view.querySelectorAll("[data-setting]")];
    items.forEach(item=>item.hidden=!normalize(item.textContent).includes(normalize(event.target.value)));
    view.querySelector(".demo-empty").hidden=items.some(item=>!item.hidden);
  });
  render();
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


// Dynamiczne linki do APK z najnowszego wydania GitHub.
(async function loadLatestRelease() {
  const links = [...document.querySelectorAll("[data-release-asset]")];
  if (!links.length) return;
  const status = document.querySelector("#release-status");
  const fallback = "https://github.com/VViktorr/GlucoKin/releases/latest";
  try {
    const response = await fetch("https://api.github.com/repos/VViktorr/GlucoKin/releases/latest", {
      headers: { Accept: "application/vnd.github+json" },
      cache: "no-store"
    });
    if (!response.ok) throw new Error("GitHub API: " + response.status);
    const release = await response.json();
    const assets = Array.isArray(release.assets) ? release.assets : [];
    const phone = assets.find(asset => /-phone\\.apk$/i.test(asset.name));
    const wear = assets.find(asset => /-wear\\.apk$/i.test(asset.name));
    const found = { phone, wear };
    links.forEach(link => {
      const asset = found[link.dataset.releaseAsset];
      if (asset && asset.browser_download_url) {
        link.href = asset.browser_download_url;
        link.setAttribute("download", asset.name);
        link.setAttribute("aria-label", link.textContent.trim() + " (" + release.tag_name + ")");
      } else {
        link.href = fallback;
      }
    });
    if (status) {
      const available = [phone && "telefon", wear && "zegarek"].filter(Boolean);
      status.textContent = "Najnowsza wersja: " + (release.tag_name || "dostępna") +
        (available.length ? " · APK: " + available.join(" i ") : " · Nie znaleziono plików APK.");
    }
  } catch (error) {
    links.forEach(link => { link.href = fallback; });
    if (status) status.textContent = "Nie udało się sprawdzić najnowszej wersji. Linki prowadzą do listy wydań.";
  }
})();
