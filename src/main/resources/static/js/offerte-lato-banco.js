/** Offerte OPT lato Banco: consultazione dell'offerta di ciascuna organizzazione (#167). */
import { api } from './area-client.js';
import { leggiElenco, ricordaElenco } from './catalogo-condiviso.js';
import { renderList, listRow } from './list-view.js';
import { leggiRubrica, rubricaPerId } from './rubrica-banco.js';
import { el } from './dom.js';
import { mostraEsito, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { descrizioneModalita, risolviEtichettaMisura, risolviMisureSconosciute, URL_RUBRICA_OPT } from './offerte-comune.js';
import { LetturaRecente } from './lettura-recente.js';
import { ripiega } from './registro-errori.js';
import { EVENTI, ascolta, pubblica } from './eventi-area.js';

/** Scheda del catalogo che mostra le offerte: le organizzazioni si leggono quando diventa visibile. */
const PANNELLO_OFFERTE = 'catalogo-view-offerte';
const ERRORE_RUBRICA = 'Impossibile leggere l’elenco delle organizzazioni. Riprova tra poco.';

/**
 * Le misure seguono il catalogo letto o modificato dal Banco nella stessa pagina e le organizzazioni seguono ogni
 * cambiamento delle OPT. Dopo ogni nuovo elenco delle organizzazioni lo pubblica per chi lo riprende.
 */
export function initOfferteLatoBanco() {
    const form = document.getElementById('consulta-offerta');
    const listaEl = document.getElementById('offerta-banco');
    if (!form || !listaEl) return;
    if (form.dataset?.offertaBancoAttiva === 'true') return;
    if (form.dataset) form.dataset.offertaBancoAttiva = 'true';

    const selectOpt = form.elements.optId;
    const submitBtn = form.querySelector('button[type="submit"]');
    const esitoEl = form.querySelector('.picus-esito');

    const mappaCatalogo = new Map();
    let catalogoCaricato = false;
    const letture = new LetturaRecente();

    const applicaCatalogo = misure => {
        if (!Array.isArray(misure)) return;
        mappaCatalogo.clear();
        for (const m of misure) mappaCatalogo.set(String(m.id), m);
        catalogoCaricato = true;
    };
    ascolta(EVENTI.MISURE_AGGIORNATE, applicaCatalogo);

    const popolaSelectOpt = voci => {
        if (!selectOpt) return;
        const rubrica = rubricaPerId(voci);
        const selezionata = String(selectOpt.value || '');
        const ordinate = [...rubrica.values()].sort((a, b) =>
            a.nome.localeCompare(b.nome, 'it', { sensitivity: 'base' }) || a.id.localeCompare(b.id)
        );

        const opzioni = [new Option('Seleziona un’organizzazione', '')];
        for (const opt of ordinate) {
            const dettagli = [];
            if (opt.riferimento) dettagli.push(opt.riferimento);
            if (opt.stato === 'REVOCATO') dettagli.push('Account revocato');
            if (opt.omonimo) dettagli.push(`ID ${opt.id}`);
            const label = dettagli.length ? `${opt.nome} · ${dettagli.join(' · ')}` : opt.nome;
            const opzione = new Option(label, opt.id);
            opzione.dataset.nome = opt.nome;
            opzione.dataset.riferimento = dettagli.join(' · ');
            opzioni.push(opzione);
        }
        selectOpt.replaceChildren(...opzioni);
        if (selezionata && rubrica.has(selezionata)) {
            selectOpt.value = selezionata;
        }
        pubblica(EVENTI.OPT_OFFERTE_ELENCATE, selectOpt);
    };

    // Senza la rubrica la scelta resta com'era e chi consulta le offerte lo sa: niente elenco parziale.
    let rubricaNonLetta = false;
    const aggiornaOpt = async (vociServer = null) => {
        let voci = vociServer;
        if (!Array.isArray(voci)) {
            try {
                voci = await leggiRubrica('OPT');
            } catch (causa) {
                rubricaNonLetta = true;
                mostraEsito(esitoEl, ERRORE_RUBRICA, { errore: true, mostraLogin: causa?.stato === 401 });
                throw causa;
            }
            ricordaElenco(URL_RUBRICA_OPT, voci);
        }
        if (rubricaNonLetta) mostraEsito(esitoEl, '');
        rubricaNonLetta = false;
        popolaSelectOpt(voci);
    };

    const caricaOffertaOpt = async optId => {
        const lettura = letture.avvia();
        pulisciErroriForm(form);
        listaEl.hidden = true;
        listaEl.replaceChildren();

        if (!optId) {
            mostraErroriForm(form, { optId: 'Seleziona un’organizzazione per consultarne l’offerta.' });
            return;
        }

        const labelOpt = selectOpt.options[selectOpt.selectedIndex]?.textContent || optId;
        if (submitBtn) submitBtn.disabled = true;
        mostraEsito(esitoEl, `Caricamento offerta di ${labelOpt}…`);

        try {
            const [offerte, misureRes] = await Promise.all([
                api(`/api/catalogo/offerte-opt/${encodeURIComponent(optId)}`, { signal: lettura.signal }),
                catalogoCaricato
                    ? Promise.resolve(null)
                    : leggiElenco('/api/catalogo/misure/tutte').catch(ripiega('Catalogo delle misure non disponibile', () => null))
            ]);
            if (!lettura.attuale()) return;
            if (misureRes) applicaCatalogo(misureRes);

            const elenco = Array.isArray(offerte) ? offerte : [];
            await risolviMisureSconosciute(elenco, mappaCatalogo);
            if (!lettura.attuale()) return;

            const righe = elenco.map(voce => {
                const info = risolviEtichettaMisura(voce.misuraId, mappaCatalogo);
                const nodo = el('article', null, 'offerta-voce');
                const cellaMisura = el('div', null, 'offerta-misura');
                cellaMisura.append(el('span', info.codice, 'misura-codice'), el('strong', info.nome));

                const cellaMod = el('div', null, 'account-cell');
                cellaMod.append(
                    el('span', 'Modalità dichiarata', 'cell-label'),
                    el('span', descrizioneModalita(voce.tramiteProfessionista))
                );

                const cellaStato = el('div', null, 'account-cell');
                cellaStato.append(
                    el('span', 'Stato in catalogo', 'cell-label'),
                    el(
                        'span',
                        info.attiva ? 'Attiva' : 'Disattivata',
                        'badge-stato ' + (info.attiva ? 'badge-confermata' : 'badge-annullata')
                    )
                );
                nodo.append(cellaMisura, cellaMod, cellaStato);
                return listRow(nodo, {
                    text: `${info.titolo} ${descrizioneModalita(voce.tramiteProfessionista)} ${info.attiva ? 'Attiva' : 'Disattivata'}`,
                    data: voce
                });
            });

            listaEl.hidden = false;
            renderList(listaEl, righe, {
                searchLabel: 'Cerca nell’offerta',
                placeholder: 'Misura o modalità',
                columns: ['Misura', 'Erogazione', 'Stato'],
                empty: 'Nessuna misura attualmente dichiarata dall’organizzazione selezionata.'
            });
            mostraEsito(
                esitoEl,
                elenco.length === 0
                    ? `Nessuna misura dichiarata da ${labelOpt}.`
                    : `${labelOpt}: ${elenco.length} ${elenco.length === 1 ? 'misura dichiarata' : 'misure dichiarate'}.`
            );
        } catch (causa) {
            if (!lettura.attuale()) return;
            mostraEsito(esitoEl, causa?.message || 'Impossibile consultare l’offerta selezionata.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
        } finally {
            if (submitBtn && lettura.attuale()) submitBtn.disabled = false;
        }
    };

    selectOpt?.addEventListener('change', () => {
        letture.annulla();
        pulisciErroriForm(form);
        if (!selectOpt.value) {
            mostraEsito(esitoEl, '');
            listaEl.hidden = true;
            listaEl.replaceChildren();
            return;
        }
        void caricaOffertaOpt(selectOpt.value);
    });

    form.addEventListener('submit', event => {
        event.preventDefault();
        return caricaOffertaOpt(selectOpt?.value || '');
    });

    const rileggiOpt = voci => aggiornaOpt(voci).catch(ripiega('Elenco delle organizzazioni non aggiornato'));
    ascolta(EVENTI.OPT_AGGIORNATE, rileggiOpt);
    // Le organizzazioni non arrivano con la pagina: si leggono quando la scheda delle offerte diventa visibile.
    ascolta(EVENTI.SCHEDA_MOSTRATA, scheda => {
        if (scheda?.pannello?.id === PANNELLO_OFFERTE) void rileggiOpt();
    });
}
