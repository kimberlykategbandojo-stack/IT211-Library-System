(function () {
  'use strict';
  const API_BASE = window.location.port === '2350' ? '' : 'http://localhost:2350';
  const TOKEN_KEY = 'ols_staff_token';
  const $ = (selector) => document.querySelector(selector);
  let overview = null;

  function escapeHtml(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, ch => ({
      '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    }[ch]));
  }

  async function request(path, options = {}) {
    const headers = Object.assign({ 'Content-Type': 'application/x-www-form-urlencoded' }, options.headers || {});
    const token = localStorage.getItem(TOKEN_KEY);
    if (token) headers['X-Session-Token'] = token;
    try {
      const response = await fetch(API_BASE + path, Object.assign({}, options, { headers }));
      let data = {};
      try { data = await response.json(); } catch (_) { /* empty response */ }
      return { ok: response.ok, data };
    } catch (_) {
      return { ok: false, data: { message: 'Cannot connect to the library server.' } };
    }
  }

  function showLogin(message) {
    $('#staffLoginPanel').hidden = false;
    $('#staffDashboard').hidden = true;
    $('#staffLoginError').textContent = message || '';
    $('#staffLoginError').hidden = !message;
  }

  function statusBadge(status) {
    const normalized = String(status || 'UNKNOWN').toUpperCase();
    const style = normalized === 'AVAILABLE' || normalized === 'ACTIVE' || normalized === 'RETURNED' || normalized === 'COMPLETED' || normalized === 'SETTLED'
      ? 'staff-badge-good' : normalized === 'OVERDUE' || normalized === 'LOST' || normalized === 'EXPIRED'
        ? 'staff-badge-alert' : 'staff-badge-neutral';
    return `<span class="staff-badge ${style}">${escapeHtml(normalized)}</span>`;
  }

  function renderRows() {
    if (!overview) return;
    const borrowingFilter = $('#borrowingFilter').value;
    const borrowings = (overview.borrowings || []).filter(record => {
      const status = record.computedStatus || record.status;
      return borrowingFilter === 'all' || status === borrowingFilter;
    });
    $('#borrowingRows').innerHTML = borrowings.length ? borrowings.map(record => {
      const status = record.computedStatus || record.status;
      return `<tr><td>${escapeHtml(record.recordId)}</td><td>${escapeHtml(record.bookTitle)}</td><td>${escapeHtml(record.studentId)}</td><td>${escapeHtml(record.borrowDate)}</td><td>${escapeHtml(record.dueDate)}</td><td>${statusBadge(status)}</td></tr>`;
    }).join('') : '<tr><td colspan="6" class="staff-empty">No borrowing records match this filter.</td></tr>';

    const lostCandidates = (overview.pendingLostConfirmations || []);
    $('#lostReviewRows').innerHTML = lostCandidates.length ? lostCandidates.map(record => `<tr><td>${escapeHtml(record.recordId)}</td><td>${escapeHtml(record.bookTitle)}</td><td>${escapeHtml(record.studentId)}</td><td>${escapeHtml(record.dueDate)}</td><td>${escapeHtml(record.overdueDays)}</td><td><button class="btn btn-danger btn-sm" data-staff-action="lost" data-id="${escapeHtml(record.recordId)}">Confirm Lost</button></td></tr>`).join('') : '<tr><td colspan="6" class="staff-empty">No books are ready for lost-book review.</td></tr>';

    const pendingReturns = overview.pendingReturns || [];
    $('#pendingReturnRows').innerHTML = pendingReturns.length ? pendingReturns.map(record => `<tr data-return-row="${escapeHtml(record.recordId)}"><td>${escapeHtml(record.studentId)}</td><td>${escapeHtml(record.bookTitle)}<br><span class="muted">${escapeHtml(record.recordId)}</span></td><td>${escapeHtml(record.dueDate)}</td><td>${escapeHtml(record.returnRequestDate)}</td><td><select data-condition aria-label="Condition for ${escapeHtml(record.bookTitle)}"><option value="none">Good condition</option><option value="minor">Minor damage</option><option value="moderate">Moderate damage</option><option value="severe">Severe damage</option></select></td><td><input data-other-penalty type="number" min="0" step="1" value="0" aria-label="Other penalty amount" /></td><td><input data-penalty-reason maxlength="240" aria-label="Penalty reason" placeholder="Reason, if applicable" /></td><td><button class="btn btn-secondary btn-sm" data-staff-action="return-good" data-id="${escapeHtml(record.recordId)}">Good Condition</button> <button class="btn btn-primary btn-sm" data-staff-action="return-penalty" data-id="${escapeHtml(record.recordId)}">With Penalty</button></td></tr>`).join('') : '<tr><td colspan="8" class="staff-empty">No return requests are awaiting inspection.</td></tr>';

    const penalties = overview.penalties || [];
    $('#penaltyRows').innerHTML = penalties.length ? penalties.map(p => `<tr><td>${escapeHtml(p.studentId)}</td><td>${escapeHtml(p.bookTitle)}<br><span class="muted">${escapeHtml(p.relatedId)}</span></td><td>${escapeHtml(p.type)}</td><td>&#8369;${escapeHtml(p.amount)}</td><td>${escapeHtml(p.reason)}</td><td>${statusBadge(p.settled ? 'SETTLED' : 'UNPAID')}</td><td>${escapeHtml(p.settlementHistory || '—')}</td><td>${p.settled ? '' : `<button class="btn btn-primary btn-sm" data-staff-action="settle" data-type="${escapeHtml(p.type)}" data-id="${escapeHtml(p.relatedId)}">Confirm settled</button>`}</td></tr>`).join('') : '<tr><td colspan="8" class="staff-empty">No penalty records.</td></tr>';

    const reservationFilter = $('#reservationFilter').value;
    const reservations = (overview.reservations || []).filter(record => reservationFilter === 'all' || record.status === reservationFilter);
    $('#reservationRows').innerHTML = reservations.length ? reservations.map(record => {
      const queue = record.queuePosition ? `#${record.queuePosition}` : (record.status === 'ACTIVE' ? 'Ready for pickup' : '—');
      return `<tr><td>${escapeHtml(record.reservationId)}</td><td>${escapeHtml(record.bookTitle)}</td><td>${escapeHtml(record.studentId)}</td><td>${escapeHtml(record.reserveDate)}</td><td>${escapeHtml(queue)}</td><td>${statusBadge(record.status)}</td></tr>`;
    }).join('') : '<tr><td colspan="6" class="staff-empty">No reservations match this filter.</td></tr>';

    const books = overview.books || [];
    $('#bookRows').innerHTML = books.length ? books.map(book => `<tr><td>${escapeHtml(book.title)}</td><td>${escapeHtml(book.author)}</td><td>${escapeHtml(book.category)}</td><td>${escapeHtml(book.availableCopies)}</td><td>${escapeHtml(book.totalCopies)}</td><td>${statusBadge(book.status)}</td></tr>`).join('') : '<tr><td colspan="6" class="staff-empty">No books found.</td></tr>';
  }

  function renderOverview(data) {
    overview = data;
    const metrics = data.metrics || {};
    const cards = [
      ['Catalog titles', metrics.bookTitles],
      ['Active borrowings', metrics.activeBorrowings],
      ['Overdue', metrics.overdueBorrowings],
      ['Active holds', metrics.activeReservations],
      ['Waiting in queue', metrics.waitingReservations]
    ];
    $('#staffMetrics').innerHTML = cards.map(([label, value]) => `<article class="staff-metric"><span>${escapeHtml(label)}</span><strong>${escapeHtml(value ?? 0)}</strong></article>`).join('');
    renderRows();
    $('#lastUpdated').textContent = 'Updated ' + new Date().toLocaleTimeString();
  }

  async function loadOverview() {
    $('#staffNotice').hidden = true;
    const response = await request('/api/staff/overview');
    if (response.ok && response.data.success) {
      $('#staffLoginPanel').hidden = true;
      $('#staffDashboard').hidden = false;
      renderOverview(response.data);
    } else if (response.data && response.data.message && response.data.message.includes('Librarian sign-in')) {
      localStorage.removeItem(TOKEN_KEY);
      showLogin('Please sign in with the librarian account to continue.');
    } else {
      $('#staffNotice').textContent = (response.data && response.data.message) || 'Could not load library activity.';
      $('#staffNotice').hidden = false;
    }
  }

  $('#staffLoginForm').addEventListener('submit', async event => {
    event.preventDefault();
    const form = event.currentTarget;
    const button = form.querySelector('button[type="submit"]');
    button.disabled = true;
    button.textContent = 'Signing in…';
    const body = new URLSearchParams(new FormData(form)).toString();
    const response = await request('/api/staff/login', { method: 'POST', body });
    button.disabled = false;
    button.textContent = 'Sign in';
    if (response.ok && response.data.success) {
      localStorage.setItem(TOKEN_KEY, response.data.token);
      form.reset();
      await loadOverview();
    } else {
      showLogin((response.data && response.data.message) || 'Librarian sign in failed.');
    }
  });

  $('#refreshStaff').addEventListener('click', loadOverview);
  $('#staffDashboard').addEventListener('click', async event => {
    const button = event.target.closest('[data-staff-action]');
    if (!button) return;
    button.disabled = true;
    const isLost = button.dataset.staffAction === 'lost';
    const isReturn = button.dataset.staffAction === 'return-good' || button.dataset.staffAction === 'return-penalty';
    const endpoint = isLost ? '/api/staff/confirm-lost' : isReturn ? '/api/staff/confirm-return' : '/api/staff/settle-penalty';
    let payload = isLost ? { recordId: button.dataset.id } : { type: button.dataset.type, relatedId: button.dataset.id };
    if (isReturn) {
      const row = button.closest('[data-return-row]');
      const category = button.dataset.staffAction === 'return-good' ? 'none' : row.querySelector('[data-condition]').value;
      const amount = button.dataset.staffAction === 'return-good' ? '0' : row.querySelector('[data-other-penalty]').value;
      const reason = button.dataset.staffAction === 'return-good' ? '' : row.querySelector('[data-penalty-reason]').value;
      payload = { recordId: button.dataset.id, damageCategory: category, otherPenalty: amount, reason };
    }
    const response = await request(endpoint, { method: 'POST', body: new URLSearchParams(payload).toString() });
    if (!response.ok) { button.disabled = false; $('#staffNotice').textContent = response.data.message || 'Action failed.'; $('#staffNotice').hidden = false; return; }
    await loadOverview();
  });
  $('#borrowingFilter').addEventListener('change', renderRows);
  $('#reservationFilter').addEventListener('change', renderRows);
  $('#staffLogout').addEventListener('click', async () => {
    await request('/api/staff/logout', { method: 'POST' });
    localStorage.removeItem(TOKEN_KEY);
    overview = null;
    showLogin('You have signed out.');
  });

  if (localStorage.getItem(TOKEN_KEY)) loadOverview();
  else showLogin('');
})();
