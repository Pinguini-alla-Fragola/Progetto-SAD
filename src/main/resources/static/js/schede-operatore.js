import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';

const PERCORSO = '/api/monitoraggio/schede-operatore';
const MASSIMO_CONTEGGIO = 9_223_372_036_854_775_807n;

const MESSAGGI = {
    conteggioNonValido: 'Il conteggio deve essere un numero intero maggiore o uguale a 0.',
    conteggioTroppoGrande: 'Il conteggio supera il valore massimo consentito (9223372036854775807).',
    voceMancante: 'Seleziona la voce di ogni conteggio.',
    oreCostoMancanti: 'Ore lavorate e costo orario lordo sono obbligatori.',
    moduloInCaricamento: 'Caricamento delle categorie in corso.',
    nessunaCategoria: 'Per il trimestre selezionato non risultano categorie. Inserisci il codice della voce.',
    invioNonDisponibile: 'Non è possibile inviare la scheda: le categorie del trimestre non sono state caricate.',
    invioRiuscito: 'Scheda inviata.',
    listaInCaricamento: 'Caricamento delle schede in corso.',
    listaVuota: 'Nessuna scheda inviata.',
    dettaglioInCaricamento: 'Caricamento del dettaglio in corso.',
    dettaglioSenzaConteggi: 'La scheda non contiene conteggi.'
};

function el(tag, text, className) {
    const node = document.createElement(tag);
    if (text != null) node.textContent = String(text);
    if (className) node.className = className;
    return node;
}

function voceRipetuta(voce) {
    return `La voce «${voce}» è presente più volte.`;
}

function messaggio(err) {
    const dettagli = Object.values(err.campi || {}).join(' ');
    const base = err.stato === 409 && err.messaggioServer ? err.messaggioServer : err.message;
    return dettagli ? `${base} ${dettagli}` : base;
}

function estraiCategorie(configurazione) {
    const lista = Array.isArray(configurazione) ? configurazione
        : configurazione?.categorie ?? configurazione?.voci ?? [];
    return lista.filter(c => c?.codice).map(c => ({ codice: c.codice, descrizione: c.descrizione || c.codice }));
}

function decodificaDettaglio(testo) {
    const token = /"(?:[^"\\]|\\[\s\S])*"|-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?/g;
    return JSON.parse(testo.replace(token, t => t.startsWith('"') ? t : '"' + t + '"'));
}

function testoOpzionale(valore) {
    const t = String(valore ?? '').trim();
    return t === '' ? null : t;
}

function numero(valore) {
    const t = String(valore ?? '').trim().replace(',', '.');
    return t === '' || Number.isNaN(Number(t)) ? null : Number(t);
}

export function valoreConteggioScheda(testo) {
    if (!/^[0-9]{1,19}$/.test(testo)) {
        throw new Error(MESSAGGI.conteggioNonValido);
    }
    const valore = BigInt(testo);
    if (valore > MASSIMO_CONTEGGIO) {
        throw new Error(MESSAGGI.conteggioTroppoGrande);
    }
    return valore.toString();
}

function serializzaSchedaJson(datiBase, conteggiExact) {
    const base = JSON.stringify(datiBase);
    const vociJson = Object.entries(conteggiExact)
        .map(([k, v]) => `${JSON.stringify(k)}:${v}`)
        .join(',');
    return `${base.slice(0, -1)},"conteggi":{${vociJson}}}`;
}

function renderDettaglio(contenitore, scheda) {
    contenitore.replaceChildren();
    const dati = scheda?.dati || {};
    const dl = el('dl', null, 'picus-dati');
    const campi = [
        ['Nome', dati.nome], ['Cognome', dati.cognome], ['Codice fiscale', dati.codiceFiscale],
        ['Luogo di nascita', dati.luogoNascita], ['Data di nascita', dati.dataNascita],
        ['Qualifica', dati.qualifica], ['Tipologia contratto', dati.tipologiaContratto],
        ['Area e livello', dati.areaLivello], ['Ore lavorate', dati.ore],
        ['Costo orario lordo', dati.costoOrarioLordo != null ? `${dati.costoOrarioLordo} €` : null]
    ];
    for (const [etichetta, valore] of campi) {
        if (valore == null || valore === '') continue;
        dl.append(el('dt', etichetta), el('dd', valore));
    }
    contenitore.append(dl);
    const voci = Object.entries(dati.conteggi || {}).sort(([a], [b]) => a.localeCompare(b, 'it'));
    if (voci.length === 0) {
        contenitore.append(el('p', MESSAGGI.dettaglioSenzaConteggi, 'picus-meta'));
        return;
    }
    const wrap = el('div', null, 'report-table-wrap');
    const table = el('table', null, 'report-table');
    const head = el('tr');
    for (const t of ['Voce', 'Conteggio dichiarato']) {
        const th = el('th', t);
        th.scope = 'col';
        head.append(th);
    }
    const thead = el('thead');
    thead.append(head);
    const tbody = el('tbody');
    for (const [voce, valore] of voci) {
        const tr = el('tr');
        tr.append(el('td', voce), el('td', valore));
        tbody.append(tr);
    }
    table.append(thead, tbody);
    wrap.append(table);
    contenitore.append(wrap);
}

export function initSchedeOperatore() {
    const form = document.getElementById('scheda');
    if (!form || form.dataset.schedeOperatoreAttivo === 'true') return;
    form.dataset.schedeOperatoreAttivo = 'true';

    const contenitoreVoci = document.getElementById('voci-scheda');
    const btnAggiungi = document.getElementById('altra-voce');
    const avviso = document.getElementById('scheda-categorie-avviso');
    const esito = form.querySelector('.form-submit .picus-esito');
    const submitBtn = form.querySelector('button[type="submit"]');
    const lista = document.getElementById('schede-mie');
    const esitoLista = document.getElementById('schede-mie-esito');
    const btnAggiorna = document.getElementById('schede-mie-aggiorna');

    let categorie = [];
    let moduloDisponibile = false;
    let invioInCorso = false;
    let progressivoModulo = 0;
    let progressivoLista = 0;
    let idDettaglio = 0;

    const aggiornaStatoControlli = () => {
        if (submitBtn) {
            submitBtn.disabled = invioInCorso || !moduloDisponibile;
        }
        if (form.elements.anno) {
            form.elements.anno.disabled = invioInCorso;
        }
        if (form.elements.trimestre) {
            form.elements.trimestre.disabled = invioInCorso;
        }
    };

    const mostraAvviso = testo => {
        avviso.textContent = testo || '';
        avviso.hidden = !testo;
    };

    const aggiornaRimozione = () => {
        const unica = contenitoreVoci.childElementCount <= 1;
        for (const b of contenitoreVoci.querySelectorAll('.rimuovi-voce')) b.hidden = unica;
    };

    const creaCampoVoce = (valoreCorrente = '') => {
        const label = el('label', null, 'campo');
        label.append(el('span', 'Voce'));
        if (categorie.length > 0) {
            const select = el('select', null, 'form-control');
            select.name = 'voce';
            select.required = true;
            const vuota = document.createElement('option');
            vuota.value = '';
            vuota.textContent = 'Seleziona una voce';
            select.append(vuota);
            for (const c of categorie) {
                const opt = document.createElement('option');
                opt.value = c.codice;
                opt.textContent = c.descrizione;
                select.append(opt);
            }
            select.value = categorie.some(c => c.codice === valoreCorrente) ? valoreCorrente : '';
            label.append(select);
        } else {
            const input = el('input', null, 'form-control');
            input.type = 'text';
            input.name = 'voce';
            input.required = true;
            input.maxLength = 64;
            input.value = valoreCorrente;
            label.append(input);
        }
        return label;
    };

    const aggiungiRiga = () => {
        const riga = el('div', null, 'count-row');
        const labelVal = el('label', null, 'campo');
        const input = el('input', null, 'form-control');
        input.type = 'text';
        input.name = 'valore';
        input.inputMode = 'numeric';
        input.pattern = '[0-9]+';
        input.required = true;
        labelVal.append(el('span', 'Conteggio'), input);
        const rimuovi = el('button', 'Rimuovi', 'btn btn-secondary btn-sm rimuovi-voce');
        rimuovi.type = 'button';
        rimuovi.addEventListener('click', () => {
            if (contenitoreVoci.childElementCount <= 1) return;
            riga.remove();
            aggiornaRimozione();
        });
        riga.append(creaCampoVoce(), labelVal, rimuovi);
        contenitoreVoci.append(riga);
        aggiornaRimozione();
        return riga.querySelector('[name="voce"]');
    };

    const ripristinaRighe = () => {
        contenitoreVoci.replaceChildren();
        aggiungiRiga();
    };

    const aggiornaCampiVoce = () => {
        for (const riga of contenitoreVoci.querySelectorAll('.count-row')) {
            const attuale = riga.querySelector('[name="voce"]')?.value;
            const vecchio = riga.querySelector('label');
            vecchio.replaceWith(creaCampoVoce(attuale));
        }
    };

    const caricaModulo = async () => {
        const richiesta = ++progressivoModulo;
        const anno = form.elements.anno.value;
        const trimestre = form.elements.trimestre.value;
        if (!anno || !trimestre) return;
        moduloDisponibile = false;
        aggiornaStatoControlli();
        mostraAvviso(MESSAGGI.moduloInCaricamento);
        try {
            const params = new URLSearchParams({ anno, trimestre });
            const modulo = await api(`${PERCORSO}/modulo?${params}`);
            if (richiesta !== progressivoModulo) return;
            categorie = estraiCategorie(modulo?.configurazioneCategorie);
            aggiornaCampiVoce();
            moduloDisponibile = true;
            aggiornaStatoControlli();
            mostraAvviso(categorie.length === 0 ? MESSAGGI.nessunaCategoria : '');
        } catch (err) {
            if (richiesta !== progressivoModulo) return;
            categorie = [];
            aggiornaCampiVoce();
            aggiornaStatoControlli();
            mostraAvviso(messaggio(err));
        }
    };

    ripristinaRighe();
    btnAggiungi?.addEventListener('click', () => aggiungiRiga()?.focus());
    form.elements.anno.addEventListener('change', () => {
        if (!invioInCorso) void caricaModulo();
    });
    form.elements.trimestre.addEventListener('change', () => {
        if (!invioInCorso) void caricaModulo();
    });

    const costruisciCorpoJson = () => {
        const conteggi = {};
        for (const riga of contenitoreVoci.querySelectorAll('.count-row')) {
            const voce = riga.querySelector('[name="voce"]').value.trim();
            const testo = riga.querySelector('[name="valore"]').value.trim();
            if (!voce) throw new Error(MESSAGGI.voceMancante);
            const valoreEsatto = valoreConteggioScheda(testo);
            if (Object.hasOwn(conteggi, voce)) throw new Error(voceRipetuta(voce));
            conteggi[voce] = valoreEsatto;
        }
        const f = form.elements;
        const ore = numero(f.ore.value);
        const costo = numero(f.costoOrarioLordo.value);
        if (ore == null || costo == null) throw new Error(MESSAGGI.oreCostoMancanti);
        const base = {
            nome: testoOpzionale(f.nome.value),
            cognome: testoOpzionale(f.cognome.value),
            luogoNascita: testoOpzionale(f.luogoNascita.value),
            dataNascita: testoOpzionale(f.dataNascita.value),
            codiceFiscale: testoOpzionale(f.codiceFiscale.value),
            qualifica: testoOpzionale(f.qualifica.value),
            tipologiaContratto: testoOpzionale(f.tipologiaContratto.value),
            areaLivello: testoOpzionale(f.areaLivello.value),
            ore,
            costoOrarioLordo: costo
        };
        return serializzaSchedaJson(base, conteggi);
    };

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (invioInCorso) return;
        esito.textContent = '';
        if (!moduloDisponibile) {
            esito.textContent = MESSAGGI.invioNonDisponibile;
            return;
        }
        let corpoJson;
        try {
            corpoJson = costruisciCorpoJson();
        } catch (err) {
            esito.textContent = err.message;
            return;
        }
        const annoInvio = form.elements.anno.value;
        const trimestreInvio = form.elements.trimestre.value;
        const params = new URLSearchParams({
            anno: annoInvio,
            trimestre: trimestreInvio
        });
        invioInCorso = true;
        aggiornaStatoControlli();
        try {
            await api(`${PERCORSO}?${params}`, {
                method: 'POST',
                body: corpoJson,
                bodyJsonSerializzato: true
            });
            esito.textContent = MESSAGGI.invioRiuscito;
            if (form.elements.anno.value === annoInvio && form.elements.trimestre.value === trimestreInvio) {
                form.reset();
                form.elements.anno.value = annoInvio;
                form.elements.trimestre.value = trimestreInvio;
                ripristinaRighe();
            }
            await caricaLista();
        } catch (err) {
            esito.textContent = messaggio(err);
        } finally {
            invioInCorso = false;
            aggiornaStatoControlli();
        }
    });

    const riga = sintesi => {
        const articolo = el('article', null, 'report-record');
        const heading = el('div', null, 'report-heading');
        const identita = el('div', null, 'report-identity');
        const periodo = `${sintesi.trimestre?.anno ?? ''} · ${sintesi.trimestre?.numero ?? ''}º trimestre`;
        identita.append(el('h3', periodo));
        const metriche = el('dl', null, 'report-metrics');
        const coppia = el('div');
        const time = el('time', sintesi.inviataIl
            ? new Date(sintesi.inviataIl).toLocaleString('it-IT', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Europe/Rome' })
            : '—');
        if (sintesi.inviataIl) time.dateTime = sintesi.inviataIl;
        const dd = el('dd');
        dd.append(time);
        coppia.append(el('dt', 'Inviata il'), dd);
        metriche.append(coppia);

        const toggle = el('button', 'Apri scheda', 'btn btn-secondary btn-sm');
        toggle.type = 'button';
        const dettaglio = el('div', null, 'record-details');
        dettaglio.id = `scheda-mia-dettaglio-${++idDettaglio}`;
        dettaglio.hidden = true;
        toggle.setAttribute('aria-controls', dettaglio.id);
        toggle.setAttribute('aria-expanded', 'false');

        let caricata = false;
        let inCorso = false;
        const carica = async () => {
            if (inCorso || caricata) return;
            inCorso = true;
            dettaglio.replaceChildren(el('p', MESSAGGI.dettaglioInCaricamento, 'picus-meta'));
            try {
                const dati = await api(`${PERCORSO}/${encodeURIComponent(sintesi.id)}`, { decodificaJson: decodificaDettaglio });
                renderDettaglio(dettaglio, dati);
                caricata = true;
            } catch (err) {
                const p = el('p', messaggio(err), 'picus-errore');
                p.setAttribute('role', 'alert');
                dettaglio.replaceChildren(p);
            } finally {
                inCorso = false;
            }
        };
        toggle.addEventListener('click', () => {
            dettaglio.hidden = !dettaglio.hidden;
            toggle.textContent = dettaglio.hidden ? 'Apri scheda' : 'Chiudi scheda';
            toggle.setAttribute('aria-expanded', String(!dettaglio.hidden));
            if (!dettaglio.hidden) void carica();
        });

        heading.append(identita, metriche, toggle);
        articolo.append(heading, dettaglio);
        return listRow(articolo, { text: `${periodo} ${sintesi.id}`, data: sintesi });
    };

    const caricaLista = async () => {
        if (!lista) return;
        const richiesta = ++progressivoLista;
        esitoLista.textContent = MESSAGGI.listaInCaricamento;
        try {
            const elenco = await api(`${PERCORSO}/mie`);
            if (richiesta !== progressivoLista) return;
            esitoLista.textContent = '';
            renderList(lista, (Array.isArray(elenco) ? elenco : []).map(riga), {
                searchLabel: 'Cerca tra le schede inviate',
                placeholder: 'Anno, trimestre o identificativo',
                empty: MESSAGGI.listaVuota
            });
        } catch (err) {
            if (richiesta !== progressivoLista) return;
            esitoLista.textContent = messaggio(err);
        }
    };

    btnAggiorna?.addEventListener('click', caricaLista);
    document.getElementById('scheda-tab-inviate')?.addEventListener('click', caricaLista);

    void caricaModulo();
    void caricaLista();
}

if (typeof document !== 'undefined' && document.getElementById('scheda')) {
    initSchedeOperatore();
}
