/** Offerte OPT lato Banco: consultazione dell'offerta di ciascuna organizzazione (#167). */
import { api } from './area-client.js';
import { leggiElenco, ricordaElenco } from './catalogo-condiviso.js';
import { renderList, listRow } from './list-view.js';
import { leggiRubrica, leggiRubricaAccount } from './rubrica-banco.js';
import { el } from './dom.js';
import { mostraEsito, mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { descrizioneModalita, risolviEtichettaMisura, risolviMisureSconosciute, URL_RUBRICA_OPT } from './offerte-comune.js';
import { ripiega } from './registro-errori.js';
import { EVENTI, ascolta, pubblica } from './eventi-area.js';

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
    let progressivo = 0;

    const applicaCatalogo = misure => {
        if (!Array.isArray(misure)) return;
        mappaCatalogo.clear();
        for (const m of misure) mappaCatalogo.set(String(m.id), m);
        catalogoCaricato = true;
    };
    ascolta(EVENTI.MISURE_AGGIORNATE, applicaCatalogo);

    const popolaSelectOpt = (vociServer = null) => {
        if (!selectOpt) return;
        const rubrica = leggiRubricaAccount('OPT', vociServer);
        const selezionata = String(selectOpt.value || '');
        const ordinate = [...rubrica.values()].sort((a, b) =>
            a.nome.localeCompare(b.nome, 'it', { sensitivity: 'base' }) || a.id.localeCompare(b.id)
        );
        if (ordinate.length === 0 && selectOpt.options.length > 1) return;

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

    const aggiornaOpt = async (vociServer = null) => {
        if (Array.isArray(vociServer)) {
            popolaSelectOpt(vociServer);
            return;
        }
        const voci = await leggiRubrica('OPT').catch(() => null);
        if (Array.isArray(voci)) ricordaElenco(URL_RUBRICA_OPT, voci);
        popolaSelectOpt(voci);
    };

    // L'elenco delle organizzazioni arriva completo nel documento: la prima volta si leggono le sue opzioni,
    // perché l'elenco Account mostra una sola pagina.
    popolaSelectOpt([...(selectOpt?.options ?? [])].filter(opzione => opzione.value).map(opzione => ({
        id: opzione.value, nome: opzione.dataset.nome, riferimento: opzione.dataset.riferimento, stato: opzione.dataset.stato
    })));

    const caricaOffertaOpt = async optId => {
        const richiesta = ++progressivo;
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
                api(`/api/catalogo/offerte-opt/${encodeURIComponent(optId)}`),
                catalogoCaricato
                    ? Promise.resolve(null)
                    : leggiElenco('/api/catalogo/misure/tutte').catch(ripiega('Catalogo delle misure non disponibile', () => null))
            ]);
            if (richiesta !== progressivo) return;
            if (misureRes) applicaCatalogo(misureRes);

            const elenco = Array.isArray(offerte) ? offerte : [];
            await risolviMisureSconosciute(elenco, mappaCatalogo);
            if (richiesta !== progressivo) return;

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
            if (richiesta !== progressivo) return;
            mostraEsito(esitoEl, causa?.message || 'Impossibile consultare l’offerta selezionata.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
        } finally {
            if (submitBtn && richiesta === progressivo) submitBtn.disabled = false;
        }
    };

    selectOpt?.addEventListener('change', () => {
        progressivo++;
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
    document.getElementById('catalogo-tab-offerte')?.addEventListener('click', () => rileggiOpt());
}
