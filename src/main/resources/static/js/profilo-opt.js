/**
 * Profilo dell'OPT: sede e referente si salvano insieme. La via si sceglie da un elenco di indirizzi di
 * OpenStreetMap, suggeriti mentre si scrive: il testo libero non si salva, così la sede finisce nel punto giusto della
 * mappa del Banco. La foto si carica appena scelta e diventa l'icona dell'OPT sulla mappa.
 */
import { iscrivi, rileggiAModuloFermo } from './aggiornamenti.js';
import { api } from './area-client.js';
import { el } from './dom.js';
import { mostraFatto } from './attesa-pulsante.js';
import {
    mostraAttesa, mostraErroreSuControllo, mostraErroriForm, mostraEsito, mostraSchedaDelPrimoErrore, pulisciErroriForm
} from './esiti-form.js';
import { urlFotoOpt } from './foto-opt.js';

const URL_PROFILO = '/api/opt/profilo';
const URL_INDIRIZZI = '/api/opt/profilo/indirizzi';
const URL_FOTO = '/api/opt/profilo/foto';
const MASSIMO_BYTE_FOTO = 2 * 1024 * 1024;
const MINIMO_CARATTERI = 3;
/** Pausa nella scrittura prima di cercare: una ricerca per parola, non per lettera. */
const PAUSA_RICERCA_MS = 350;
export const SCEGLI_DALL_ELENCO = 'Scegli l’indirizzo dall’elenco.';
const AGGIUNGI_CIVICO = 'Aggiungi il numero civico e scegli di nuovo.';
const NESSUN_INDIRIZZO = 'Nessun indirizzo trovato nel tuo comune: controlla la via.';
const RICERCA_IN_CORSO = 'Ricerca degli indirizzi…';
const CAMPI_PROFILO = ['nome', 'cognome', 'telefono'];

/**
 * Elenco dei suggerimenti sotto il campo della sede, come combobox: frecce per muoversi, Invio per scegliere, Esc per
 * chiudere. Un suggerimento senza numero civico completa il campo e chiede il civico. Ogni modifica del testo, la
 * chiusura e l'uscita dal campo scartano le opzioni mostrate e la ricerca in corso: una risposta in ritardo non
 * riapre l'elenco e non si sceglie un indirizzo che non corrisponde più al testo.
 *
 * @returns {{ scelta: () => string | null, chiudi: () => void, ricomincia: () => void }} la scelta firmata
 *     dell'indirizzo scelto; chiudi lascia la scelta, ricomincia la toglie
 */
export function collegaSceltaIndirizzo(campo, riquadro, { cerca, attendi = setTimeout, annulla = clearTimeout }) {
    const elenco = riquadro.querySelector('[role="listbox"]');
    let opzioni = [];
    let attiva = -1;
    let scelta = null;
    let attesa = null;
    let ricerca = 0;
    /**
     * Pressione iniziata su un indirizzo e non ancora diventata un click. Su iPhone il tocco toglie il focus al campo
     * prima del click: finché vale, l'uscita dal campo non chiude l'elenco, altrimenti il click cadrebbe sotto l'elenco.
     */
    let sceltaInCorso = false;
    /** Il campo ha perso il focus durante la pressione: se il click non arriva, l'uscita si completa poi. */
    let uscitaRimandata = false;

    /** La ricerca in attesa o in corso non mostra più nulla. */
    const interrompi = () => {
        annulla(attesa);
        attesa = null;
        ricerca++;
    };

    const chiudi = () => {
        sceltaInCorso = false;
        uscitaRimandata = false;
        interrompi();
        opzioni = [];
        elenco.replaceChildren();
        riquadro.hidden = true;
        campo.setAttribute('aria-expanded', 'false');
        campo.removeAttribute('aria-activedescendant');
        attiva = -1;
    };

    const evidenzia = indice => {
        attiva = indice;
        opzioni.forEach((opzione, i) => opzione.nodo.setAttribute('aria-selected', String(i === indice)));
        if (indice < 0) campo.removeAttribute('aria-activedescendant');
        else campo.setAttribute('aria-activedescendant', opzioni[indice].nodo.id);
    };

    const scegli = indice => {
        const { suggerimento } = opzioni[indice];
        chiudi();
        if (suggerimento.scelta) {
            campo.value = suggerimento.indirizzo;
            scelta = suggerimento.scelta;
            return;
        }
        campo.value = `${suggerimento.indirizzo} `;
        campo.focus();
        mostraStato(AGGIUNGI_CIVICO);
    };

    function mostraStato(testo) {
        opzioni = [];
        const voce = el('li', testo, 'suggerimenti-stato');
        voce.setAttribute('role', 'option');
        voce.setAttribute('aria-disabled', 'true');
        elenco.replaceChildren(voce);
        riquadro.hidden = false;
        campo.setAttribute('aria-expanded', 'true');
        evidenzia(-1);
    }

    function mostra(suggerimenti) {
        if (!suggerimenti.length) { mostraStato(NESSUN_INDIRIZZO); return; }
        opzioni = suggerimenti.map((suggerimento, i) => {
            const nodo = el('li', null, 'suggerimento');
            nodo.id = `${elenco.id}-${i}`;
            nodo.setAttribute('role', 'option');
            nodo.setAttribute('aria-selected', 'false');
            nodo.append(el('strong', suggerimento.indirizzo), el('span', suggerimento.dettaglio));
            // Sul computer annullare pointerdown tiene il focus nel campo; su iPhone il campo lo perde comunque.
            nodo.addEventListener('pointerdown', evento => {
                sceltaInCorso = true;
                evento.preventDefault();
            });
            nodo.addEventListener('click', () => scegli(i));
            return { nodo, suggerimento };
        });
        elenco.replaceChildren(...opzioni.map(opzione => opzione.nodo));
        riquadro.hidden = false;
        campo.setAttribute('aria-expanded', 'true');
        evidenzia(-1);
    }

    async function avvia(testo, numero) {
        attesa = null;
        try {
            const suggerimenti = await cerca(testo);
            if (numero === ricerca) mostra(suggerimenti ?? []);
        } catch (causa) {
            if (numero === ricerca) mostraStato(causa?.campi?.indirizzo || causa?.message || NESSUN_INDIRIZZO);
        }
    }

    campo.addEventListener('input', () => {
        scelta = null;
        pulisciErroreCampo(campo);
        const testo = campo.value.trim();
        if (testo.length < MINIMO_CARATTERI) {
            chiudi();
            return;
        }
        interrompi();
        // Le opzioni della ricerca precedente non si scelgono più: al loro posto, la ricerca nuova.
        if (!riquadro.hidden) mostraStato(RICERCA_IN_CORSO);
        const numero = ricerca;
        attesa = attendi(() => avvia(testo, numero), PAUSA_RICERCA_MS);
    });

    campo.addEventListener('keydown', evento => {
        sceltaInCorso = false;
        if (evento.key === 'Escape') {
            // Anche a elenco chiuso: la ricerca in attesa o in corso non lo riapre.
            if (!riquadro.hidden) evento.preventDefault();
            chiudi();
            return;
        }
        if (riquadro.hidden) return;
        if (evento.key === 'ArrowDown' || evento.key === 'ArrowUp') {
            if (!opzioni.length) return;
            evento.preventDefault();
            const passo = evento.key === 'ArrowDown' ? 1 : -1;
            evidenzia((attiva + passo + opzioni.length) % opzioni.length);
        } else if (evento.key === 'Enter' && attiva >= 0) {
            evento.preventDefault();
            scegli(attiva);
        }
    });

    /** Scorrere l'elenco con il dito, o uscirne con il mouse premuto, non è una scelta. */
    const annullaScelta = () => {
        sceltaInCorso = false;
        if (uscitaRimandata) chiudi();
    };

    campo.addEventListener('focus', () => { uscitaRimandata = false; });
    campo.addEventListener('blur', () => {
        // Il click sull'indirizzo toccato arriva dopo e lo sceglie.
        if (sceltaInCorso) uscitaRimandata = true;
        else chiudi();
    });
    elenco.addEventListener('pointercancel', annullaScelta);
    elenco.addEventListener('pointerleave', evento => { if (evento.pointerType === 'mouse') annullaScelta(); });

    return {
        scelta: () => scelta,
        chiudi,
        ricomincia: () => { scelta = null; chiudi(); }
    };
}

function pulisciErroreCampo(campo) {
    if (campo.getAttribute('aria-invalid') !== 'true') return;
    campo.removeAttribute('aria-invalid');
    for (const errore of campo.parentElement?.querySelectorAll?.('.picus-errore') ?? []) errore.remove();
}

const testo = (modulo, nome) => modulo.elements.namedItem(nome)?.value.trim() ?? '';

/**
 * Durante il salvataggio i campi si leggono ma non si modificano, così la risposta non cancella quello che si scrive
 * nel frattempo; dopo un errore restano i dati inseriti, per riprovare.
 */
function blocca(modulo, campi, bloccati) {
    for (const campo of campi) campo.readOnly = bloccati;
    modulo.setAttribute('aria-busy', String(bloccati));
}

/**
 * @param {Document} [doc]
 * Un profilo cambiato altrove (un'altra scheda, un altro dispositivo) si rilegge da solo, ma solo se qui il modulo è
 * fermo: nessun campo diverso dall'ultimo salvataggio, nessun campo in uso, nessun salvataggio in corso. Quello che si
 * sta scrivendo non si perde mai; un segnale arrivato con il modulo in uso si recupera appena il fuoco esce dal modulo o
 * il salvataggio finisce.
 *
 * @param {Document} [doc]
 * @param {{api?: typeof api, attendi?: typeof setTimeout, annulla?: typeof clearTimeout, segui?: typeof iscrivi}}
 *     [dipendenze] per i test
 */
export function collegaProfiloOpt(doc = document, { api: chiamata = api, attendi, annulla, segui = iscrivi } = {}) {
    collegaFotoOpt(doc, chiamata);
    const modulo = doc.getElementById('modulo-profilo-opt');
    if (!modulo) return;
    const campoIndirizzo = modulo.elements.namedItem('indirizzo');
    // Il modulo copre due schede del profilo, ognuna con il suo «Salva»: l'esito compare accanto a quello premuto.
    const invio = modulo.querySelector('button[type="submit"]');
    const invii = () => [...(modulo.querySelectorAll?.('button[type="submit"]') ?? [invio])];
    const esitoDi = pulsante => pulsante?.closest?.('.form-submit')?.querySelector('.picus-esito')
        ?? modulo.querySelector('.form-submit .picus-esito');
    let esito = esitoDi(null);
    const campiModificabili = [campoIndirizzo, ...CAMPI_PROFILO.map(nome => modulo.elements.namedItem(nome))];
    let sedeSalvata = campoIndirizzo.value.trim();
    const valori = () => Object.fromEntries(CAMPI_PROFILO.map(nome => [nome, modulo.elements.namedItem(nome).value]));
    let salvati = valori();
    const sede = collegaSceltaIndirizzo(campoIndirizzo, modulo.querySelector('[data-suggerimenti]'), {
        cerca: valore => chiamata(`${URL_INDIRIZZI}?testo=${encodeURIComponent(valore)}`, { condividi: false }),
        ...(attendi ? { attendi } : {}),
        ...(annulla ? { annulla } : {})
    });

    modulo.addEventListener('submit', async evento => {
        evento.preventDefault();
        if (invio.disabled) return;
        esito = esitoDi(evento.submitter);
        pulisciErroriForm(modulo);
        const scelta = sede.scelta();
        if (!scelta && campoIndirizzo.value.trim() !== sedeSalvata) {
            mostraEsito(esito, '');
            mostraErroreSuControllo(campoIndirizzo, SCEGLI_DALL_ELENCO);
            mostraSchedaDelPrimoErrore(modulo, doc);
            campoIndirizzo.focus();
            return;
        }
        const corpo = { sede: scelta, ...Object.fromEntries(CAMPI_PROFILO.map(nome => [nome, testo(modulo, nome)])) };
        rilettura.salva();
        for (const pulsante of invii()) pulsante.disabled = true;
        sede.chiudi();
        blocca(modulo, campiModificabili, true);
        mostraAttesa(esito, 'Salvataggio del profilo');
        try {
            const salvato = await chiamata(URL_PROFILO, { method: 'PUT', body: corpo });
            campoIndirizzo.value = salvato?.sede ?? '';
            sedeSalvata = campoIndirizzo.value;
            sede.ricomincia();
            for (const nome of CAMPI_PROFILO) modulo.elements.namedItem(nome).value = salvato?.[nome] ?? '';
            salvati = valori();
            // Il profilo mostra già i dati salvati: basta la spunta sul pulsante premuto.
            mostraEsito(esito, '');
            mostraFatto(evento.submitter ?? invio, 'Salvato');
        } catch (causa) {
            if (Object.keys(causa?.campi ?? {}).length) {
                mostraEsito(esito, '');
                mostraErroriForm(modulo, causa.campi);
                mostraSchedaDelPrimoErrore(modulo, doc);
            } else {
                mostraEsito(esito, causa?.message || 'Profilo non salvato. Riprova.',
                    { errore: true, mostraLogin: causa?.stato === 401 });
            }
        } finally {
            blocca(modulo, campiModificabili, false);
            for (const pulsante of invii()) pulsante.disabled = false;
        }
        await rilettura.riprova();
    });

    const fermo = (fuocoUscito = false) => !invio.disabled && (fuocoUscito || !modulo.contains?.(doc.activeElement))
        && campoIndirizzo.value.trim() === sedeSalvata
        && CAMPI_PROFILO.every(nome => modulo.elements.namedItem(nome).value === salvati[nome]);
    const rilettura = rileggiAModuloFermo(modulo, {
        fermo,
        leggi: ({ automatica, signal }) => chiamata(URL_PROFILO, { automatica, signal }),
        mostra: letto => {
            campoIndirizzo.value = letto.sede ?? '';
            sedeSalvata = campoIndirizzo.value.trim();
            sede.ricomincia();
            for (const nome of CAMPI_PROFILO) modulo.elements.namedItem(nome).value = letto[nome] ?? '';
            salvati = valori();
        }
    });
    segui('utenze', rilettura.segnala);
}

/** Foto dell'OPT: si carica appena scelta, si toglie con «Rimuovi». */
function collegaFotoOpt(doc, chiamata) {
    const moduloFoto = doc.getElementById('modulo-foto-opt');
    if (!moduloFoto) return;
    const optId = moduloFoto.dataset.optId;
    const esitoFoto = moduloFoto.querySelector('.picus-esito');
    const sceltaFoto = moduloFoto.querySelector('input[name="foto"]');
    const rimuovi = moduloFoto.querySelector('[data-rimuovi-foto]');

    const mostraFoto = versione => {
        const url = versione != null && optId ? urlFotoOpt(optId, versione) : '';
        for (const foto of doc.querySelectorAll('[data-foto-account]')) {
            if (url) foto.src = url;
            else foto.removeAttribute('src');
            foto.hidden = !url;
        }
        if (rimuovi) rimuovi.hidden = !url;
    };

    sceltaFoto?.addEventListener('change', async () => {
        const file = sceltaFoto.files?.[0];
        if (!file) return;
        if (!['image/png', 'image/jpeg'].includes(file.type)) {
            mostraEsito(esitoFoto, 'Usa un’immagine PNG o JPEG.', { errore: true });
        } else if (file.size > MASSIMO_BYTE_FOTO) {
            mostraEsito(esitoFoto, 'L’immagine supera i 2 MB.', { errore: true });
        } else {
            const dati = new FormData();
            dati.append('foto', file);
            sceltaFoto.disabled = true;
            rimuovi.disabled = true;
            mostraAttesa(esitoFoto, 'Caricamento della foto');
            try {
                const sede = await chiamata(URL_FOTO, { method: 'PUT', body: dati });
                mostraFoto(sede.fotoVersione);
                mostraEsito(esitoFoto, '');
            } catch (causa) {
                mostraEsito(esitoFoto, causa.campi?.foto || causa.message, { errore: true, mostraLogin: causa.stato === 401 });
            } finally {
                sceltaFoto.disabled = false;
                rimuovi.disabled = false;
            }
        }
        sceltaFoto.value = '';
    });

    rimuovi?.addEventListener('click', async () => {
        sceltaFoto.disabled = true;
        rimuovi.disabled = true;
        try {
            await chiamata(URL_FOTO, { method: 'DELETE' });
            mostraFoto(null);
            mostraEsito(esitoFoto, 'Foto rimossa: sulla mappa torna l’icona predefinita.');
            sceltaFoto?.closest('label')?.focus?.();
        } catch (causa) {
            mostraEsito(esitoFoto, causa.message, { errore: true, mostraLogin: causa.stato === 401 });
        } finally {
            sceltaFoto.disabled = false;
            rimuovi.disabled = false;
        }
    });
}
