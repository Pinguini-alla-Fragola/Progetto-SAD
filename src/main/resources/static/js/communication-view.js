import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { interruttoreDettaglio } from './riga-espandibile.js';
import { el } from './dom.js';
import { avvisiEmail, descriviAvviso, statoAvvisoDestinatario } from './avvisi-email.js';

const audiences = { TUTTE_LE_OPT: 'Tutte le OPT', GRUPPO_OPT: 'Gruppo di OPT',
    TUTTI_GLI_OPERATORI: 'Tutti gli operatori', GRUPPO_OPERATORI: 'Gruppo di operatori', TUTTI: 'Tutti' };
const formats = { 'application/pdf': 'PDF', 'image/png': 'PNG', 'image/jpeg': 'JPEG', 'text/plain': 'TXT' };

function button(text) {
    const node = el('button', text, 'btn btn-secondary btn-sm');
    node.type = 'button';
    return node;
}
function size(bytes) {
    if (bytes == null) return '';
    if (bytes < 1024) return bytes + ' B';
    return new Intl.NumberFormat('it-IT', { maximumFractionDigits: 1 }).format(bytes / (bytes < 1048576 ? 1024 : 1048576)) + (bytes < 1048576 ? ' KB' : ' MB');
}

function attachments(message) {
    const metadata = new Map((message.dettagliAllegati || []).map(file => [file.id, file]));
    const files = el('section', null, 'message-attachments');
    files.setAttribute('aria-label', 'Allegati');
    const list = el('ul', null, 'attachment-list');
    for (const id of message.allegati) {
        const file = metadata.get(id);
        const item = el('li');
        const link = el('a', null, 'attachment-link');
        link.href = '/api/comunicazioni/allegati/' + id;
        if (file) link.download = file.nomeFile;
        link.append(el('span', 'Scarica ', 'sr-only'), el('strong', file?.nomeFile || 'Allegato'));
        const details = [formats[file?.tipoMime], size(file?.dimensione)].filter(Boolean).join(' · ');
        if (details) link.append(el('span', details, 'picus-meta'));
        item.append(link);
        list.append(item);
    }
    files.append(el('h4', 'Allegati'), list);
    return files;
}

function receiptRows(data, formatDate, avvisoDi) {
    const nameCounts = new Map();
    for (const receipt of data) {
        const key = receipt.nomeVisualizzato.toLocaleLowerCase('it');
        nameCounts.set(key, (nameCounts.get(key) ?? 0) + 1);
    }
    return data.map(receipt => {
        const confirmedAt = receipt.confermataIl;
        const state = confirmedAt ? 'Confermata' : 'In attesa di conferma';
        const row = el('div', null, 'receipt-row');
        const name = receipt.nomeVisualizzato;
        const recipient = el('div');
        recipient.append(el('strong', name));
        const homonym = nameCounts.get(name.toLocaleLowerCase('it')) > 1;
        if (homonym) recipient.append(el('p', 'ID account ' + receipt.destinatarioId, 'picus-meta'));
        const detail = el('span', state, 'picus-meta receipt-state');
        detail.setAttribute('data-confermata', String(Boolean(confirmedAt)));
        if (confirmedAt) {
            const time = el('time', formatDate(confirmedAt));
            time.dateTime = confirmedAt;
            detail.append(' · ', time);
        }
        row.append(recipient, detail);
        const avviso = avvisoDi?.(receipt.destinatarioId);
        if (avviso) row.append(statoAvvisoDestinatario(avviso));
        return listRow(row, {
            text: homonym ? name + ' ' + receipt.destinatarioId : name,
            filters: { stato: state, email: avviso && descriviAvviso(avviso).testo }
        });
    });
}

/** Ricezioni confermate nell'app; con {@code email} anche lo stato dell'avviso email di ogni destinatario. */
function receiptPanel(message, formatDate, email) {
    const panel = el('section', null, 'receipt-panel');
    panel.setAttribute('aria-label', 'Ricezione');
    const heading = el('div', null, 'receipt-heading');
    const summary = el('p', null, 'receipt-summary');
    // Barra di avanzamento e conteggi: si capisce a colpo d'occhio quanti hanno confermato.
    const progress = el('div', null, 'receipt-progress');
    progress.setAttribute('aria-hidden', 'true');
    const progressBar = el('span');
    progress.append(progressBar);
    const counts = el('div', null, 'receipt-counts');
    heading.append(el('h4', 'Ricezione'), summary, progress, counts);
    const status = el('p', null, 'picus-esito');
    status.setAttribute('role', 'status');
    const receipts = el('div');
    panel.append(heading, status, receipts);
    let data = null;
    const filters = [{ key: 'stato', label: 'Ricezione' }];
    if (email) filters.push({ key: 'email', label: 'Email' });
    const draw = () => renderList(receipts, receiptRows(data, formatDate, email?.avvisoDi), {
        searchLabel: 'Cerca destinatari', filters, empty: 'Nessun destinatario.'
    });
    if (email) email.alCambio = () => { if (data) draw(); };

    async function load() {
        if (panel.getAttribute('aria-busy') === 'true') return;
        panel.setAttribute('aria-busy', 'true');
        summary.textContent = '';
        receipts.hidden = true;
        status.classList.remove('picus-errore');
        status.textContent = 'Caricamento riscontri…';
        try {
            [data] = await Promise.all([api('/api/comunicazioni/' + message.id + '/riscontri'), email?.carica()]);
            const confirmed = data.filter(receipt => receipt.confermataIl).length;
            summary.textContent = `${confirmed} di ${data.length} ricezioni confermate`;
            if (progressBar.style) progressBar.style.width = (data.length ? Math.round(confirmed * 100 / data.length) : 0) + '%';
            counts.replaceChildren(
                el('span', confirmed + ' confermate', 'receipt-count receipt-count-ok'),
                el('span', (data.length - confirmed) + ' in attesa', 'receipt-count receipt-count-wait'));
            draw();
            receipts.hidden = false;
            status.textContent = '';
        } catch (error) {
            status.textContent = error.message + ' Chiudi e riapri la comunicazione per riprovare.';
            status.classList.add('picus-errore');
        } finally {
            panel.removeAttribute('aria-busy');
        }
    }
    return { panel, load };
}

function confirmation(message, onConfirm) {
    const footer = el('div', null, 'message-actions');
    const confirm = button('Confermo la ricezione');
    confirm.classList.replace('btn-secondary', 'btn-primary');
    const status = el('p', null, 'picus-esito');
    status.setAttribute('role', 'status');
    confirm.addEventListener('click', async () => {
        confirm.disabled = true;
        try {
            await api('/api/comunicazioni/' + message.id + '/ricezione', { method: 'POST' });
            document.dispatchEvent(new Event('comunicazioni:ricezione-confermata'));
            await onConfirm();
        } catch (error) {
            status.textContent = error.message;
            status.classList.add('picus-errore');
            confirm.disabled = false;
        }
    });
    footer.append(confirm, status);
    return footer;
}

export function communicationCards(messages, { banco, formatDate, onConfirm, conRiscontri = false, conConferma = false, conAvvisiEmail = false }) {
    return messages.map(message => {
        const card = el('article', null, 'message-entry');
        card.setAttribute('role', 'listitem');
        card.setAttribute('data-comunicazione', message.id);
        const header = el('header', null, 'message-heading');
        const identity = el('div', null, 'message-identity');
        const title = message.titolo || 'Comunicazione senza oggetto';
        const audience = audiences[message.destinatariTipo] || message.destinatariTipo;
        const state = banco ? null : (message.confermataIl ? 'Confermata' : 'Da confermare');
        const preview = message.contenuto.replace(/\s+/g, ' ').trim();
        identity.append(el('h3', title), el('span', preview, 'message-preview'));
        if (state) card.setAttribute('data-ricezione', message.confermataIl ? 'confermata' : 'da-confermare');
        const time = el('time', formatDate(message.inviataIl), 'message-date');
        time.dateTime = message.inviataIl;
        const details = el('div', null, 'message-details');
        details.id = 'message-details-' + message.id;
        details.hidden = true;
        let receipts;
        const toggle = interruttoreDettaglio(details, title, () => receipts?.load());
        const files = message.allegati.length ? el('span', String(message.allegati.length), 'message-files') : el('span');
        if (message.allegati.length) files.title = message.allegati.length === 1 ? '1 allegato' : message.allegati.length + ' allegati';
        // Al Banco serve sapere a chi è andata; a chi la riceve, se deve ancora confermarla.
        const status = banco ? el('span', audience, 'message-audience') : el('span', state, 'status-label message-state');
        header.append(identity, files, status, time, toggle);
        const reading = el('div', null, 'message-reading');
        reading.append(el('p', message.contenuto, 'message-body picus-testo'));
        if (message.allegati.length) reading.append(attachments(message));
        const side = el('aside', null, 'message-side');
        side.setAttribute('aria-label', 'Invio e ricezione');
        const facts = el('dl', null, 'message-facts');
        const fact = (label, value) => {
            const pair = el('div');
            pair.append(el('dt', label), el('dd', value));
            facts.append(pair);
        };
        fact('Inviata a', audience);
        fact('Data', formatDate(message.inviataIl));
        if (!banco && message.confermataIl) fact('Ricezione confermata', formatDate(message.confermataIl));
        side.append(facts);
        details.append(reading, side);

        if (banco && conRiscontri) {
            // Una scheda tolta dall'elenco, per esempio cambiando pagina, resta aperta ma non è più nella pagina.
            const email = conAvvisiEmail ? avvisiEmail(message.id, { aperto: () => details.isConnected && !details.hidden }) : null;
            receipts = receiptPanel(message, formatDate, email);
            // Le ricezioni hanno tutta la larghezza sotto il testo: nella colonna laterale diventavano un elenco infinito.
            if (email) side.append(email.sezione);
            details.classList.add('message-details-receipts');
            card.dataset.receipts = 'true';
        } else if (!banco && conConferma && !message.confermataIl) {
            side.append(confirmation(message, onConfirm));
        }
        if (receipts) details.append(receipts.panel);
        card.append(header, details);
        return card;
    });
}
