/**
 * Profilo dell'OPT: sede, orari e referente si salvano insieme. La via si sceglie da un elenco di indirizzi di
 * OpenStreetMap, suggeriti mentre si scrive: il testo libero non si salva, così la sede finisce nel punto giusto della
 * mappa del Banco. La foto si carica appena scelta e diventa l'icona dell'OPT sulla mappa.
 */
import { api } from './area-client.js';
import { el } from './dom.js';
import { mostraErroreSuControllo, mostraErroriForm, mostraEsito, pulisciErroriForm } from './esiti-form.js';
import { urlFotoOpt } from './mappa-sedi.js';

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
const CAMPI_PROFILO = ['orariApertura', 'nome', 'cognome', 'telefono', 'email'];

/**
 * Elenco dei suggerimenti sotto il campo della sede, come combobox: frecce per muoversi, Invio per scegliere, Esc per
 * chiudere. Un suggerimento senza numero civico completa il campo e chiede il civico.
 *
 * @returns {{ scelta: () => string | null, ricomincia: () => void }} la scelta firmata dell'indirizzo scelto
 */
export function collegaSceltaIndirizzo(campo, riquadro, { cerca, attendi = setTimeout, annulla = clearTimeout }) {
    const elenco = riquadro.querySelector('[role="listbox"]');
    let opzioni = [];
    let attiva = -1;
    let scelta = null;
    let attesa = null;
    let ricerca = 0;

    const chiudi = () => {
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
            // Il clic non toglie il focus al campo: l'elenco resta aperto fino alla scelta.
            nodo.addEventListener('pointerdown', evento => evento.preventDefault());
            nodo.addEventListener('click', () => scegli(i));
            return { nodo, suggerimento };
        });
        elenco.replaceChildren(...opzioni.map(opzione => opzione.nodo));
        riquadro.hidden = false;
        campo.setAttribute('aria-expanded', 'true');
        evidenzia(-1);
    }

    async function avvia(testo) {
        const numero = ++ricerca;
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
        annulla(attesa);
        const testo = campo.value.trim();
        if (testo.length < MINIMO_CARATTERI) {
            ricerca++;
            chiudi();
            return;
        }
        attesa = attendi(() => avvia(testo), PAUSA_RICERCA_MS);
    });

    campo.addEventListener('keydown', evento => {
        if (riquadro.hidden) return;
        if (evento.key === 'ArrowDown' || evento.key === 'ArrowUp') {
            if (!opzioni.length) return;
            evento.preventDefault();
            const passo = evento.key === 'ArrowDown' ? 1 : -1;
            evidenzia((attiva + passo + opzioni.length) % opzioni.length);
        } else if (evento.key === 'Enter' && attiva >= 0) {
            evento.preventDefault();
            scegli(attiva);
        } else if (evento.key === 'Escape') {
            evento.preventDefault();
            chiudi();
        }
    });

    campo.addEventListener('blur', chiudi);

    return {
        scelta: () => scelta,
        ricomincia: () => { scelta = null; ricerca++; chiudi(); }
    };
}

function pulisciErroreCampo(campo) {
    if (campo.getAttribute('aria-invalid') !== 'true') return;
    campo.removeAttribute('aria-invalid');
    for (const errore of campo.parentElement?.querySelectorAll?.('.picus-errore') ?? []) errore.remove();
}

const testo = (modulo, nome) => modulo.elements.namedItem(nome)?.value.trim() ?? '';

/**
 * @param {Document} [doc]
 * @param {{api?: typeof api, attendi?: typeof setTimeout, annulla?: typeof clearTimeout}} [dipendenze] per i test
 */
export function collegaProfiloOpt(doc = document, { api: chiamata = api, attendi, annulla } = {}) {
    collegaFotoOpt(doc, chiamata);
    const modulo = doc.getElementById('modulo-profilo-opt');
    if (!modulo) return;
    const campoIndirizzo = modulo.elements.namedItem('indirizzo');
    const esito = modulo.querySelector('.form-submit .picus-esito');
    const invio = modulo.querySelector('button[type="submit"]');
    let sedeSalvata = campoIndirizzo.value.trim();
    const sede = collegaSceltaIndirizzo(campoIndirizzo, modulo.querySelector('[data-suggerimenti]'), {
        cerca: valore => chiamata(`${URL_INDIRIZZI}?testo=${encodeURIComponent(valore)}`, { condividi: false }),
        ...(attendi ? { attendi } : {}),
        ...(annulla ? { annulla } : {})
    });

    modulo.addEventListener('submit', async evento => {
        evento.preventDefault();
        if (invio.disabled) return;
        pulisciErroriForm(modulo);
        const scelta = sede.scelta();
        if (!scelta && campoIndirizzo.value.trim() !== sedeSalvata) {
            mostraEsito(esito, '');
            mostraErroreSuControllo(campoIndirizzo, SCEGLI_DALL_ELENCO);
            campoIndirizzo.focus();
            return;
        }
        const corpo = { sede: scelta, ...Object.fromEntries(CAMPI_PROFILO.map(nome => [nome, testo(modulo, nome)])) };
        invio.disabled = true;
        mostraEsito(esito, 'Salvataggio del profilo…');
        try {
            const salvato = await chiamata(URL_PROFILO, { method: 'PUT', body: corpo });
            campoIndirizzo.value = salvato?.sede ?? '';
            sedeSalvata = campoIndirizzo.value;
            sede.ricomincia();
            for (const nome of CAMPI_PROFILO) modulo.elements.namedItem(nome).value = salvato?.[nome] ?? '';
            mostraEsito(esito, 'Profilo salvato.');
        } catch (causa) {
            if (Object.keys(causa?.campi ?? {}).length) {
                mostraEsito(esito, '');
                mostraErroriForm(modulo, causa.campi);
            } else {
                mostraEsito(esito, causa?.message || 'Impossibile salvare il profilo. Riprova.',
                    { errore: true, mostraLogin: causa?.stato === 401 });
            }
        } finally {
            invio.disabled = false;
        }
    });
}

/** Foto dell'OPT: si carica appena scelta, si toglie con «Rimuovi». */
function collegaFotoOpt(doc, chiamata) {
    const moduloFoto = doc.getElementById('modulo-foto-opt');
    if (!moduloFoto) return;
    const optId = moduloFoto.dataset.optId;
    const esitoFoto = moduloFoto.querySelector('.picus-esito');
    const sceltaFoto = moduloFoto.elements.namedItem('foto');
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
            mostraEsito(esitoFoto, 'Caricamento della foto…');
            try {
                const sede = await chiamata(URL_FOTO, { method: 'PUT', body: dati });
                mostraFoto(sede.fotoVersione);
                mostraEsito(esitoFoto, 'Foto aggiornata.');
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
