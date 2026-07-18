function runStartWebsiteWatch() {
  return startWebsiteWatch_();
}

function runPrimeWebsiteSyncToken() {
  return primeWebsiteSyncToken_();
}

function runHandleWebsitePush() {
  return handleWebsiteCalendarPush_();
}

/*********** TRANSPOLINK UNIFIED WEB API ***********/

// Shared secret for authentication
const API_SHARED_SECRET = 'Abcd1234';

// Shared Drive folder for receipts
const RECEIPT_FOLDER_ID = '0AA7zlLERtYmBUk9PVA';

/*********** CALENDAR CONFIG ***********/
const BOOKING_CALENDAR_ID = 'c_b6a1455854d97512ee5bc99a98a4e0f829637b31535501d13a4023a3961f32e1@group.calendar.google.com';
// Optional: only if you want Macau holidays via API (for the checkbox)
const HOLIDAY_CALENDAR_ID = 'en.mo#holiday@group.v.calendar.google.com';
const WEBSITE_BOOKING_CALENDAR_ID = 'c_8ff6573c89240366a367c48ded7d3df38bf6bdf3c0c6e98fa0024d1ff5bdc01a@group.calendar.google.com';
const WEBSITE_CALENDAR_ID = WEBSITE_BOOKING_CALENDAR_ID;
const MACAU_TZ = 'Asia/Macau';
const MACAU_UTC_OFFSET = '+08:00';
const FLIGHT_CHECKPOINT_MINUTES_BEFORE = [24 * 60, 12 * 60, 6 * 60, 2 * 60, 60, 30];
const FLIGHT_POST_ARRIVAL_MINUTES = 5;
const FLIGHT_FORCE_COMPLETE_AFTER_BOOKING_MINUTES = 180;
const BOOKING_TITLE_MIGRATION_PROP = 'booking_title_migration_v2_done';

/**
 * Handle POST requests from the Android app.
 */
function doPost(e) {
  try {
    // Handle Google Calendar push notifications (no auth token)
    const hdr = e && e.headers ? e.headers : {};
    if (hdr['X-Goog-Resource-State'] || hdr['x-goog-resource-state']) {
      return json_(handleWebsiteCalendarPush_());
    }

    if (!e || !e.postData || !e.postData.contents) {
      return json_({ ok: false, error: 'No post data' });
    }

    const body = JSON.parse(e.postData.contents);
    const ss = SpreadsheetApp.getActive();

    /***** BRANCH 1: main app calls using token + type *****/
    if (body.type) {
      if (body.token !== API_SHARED_SECRET) {
        return json_({ ok: false, error: 'Unauthorized' });
      }

      // ---------- LOGS & FUEL ----------
      if (body.type === 'log') return json_(handleAddLog_(ss, body));
      if (body.type === 'fuel') return json_(handleAddFuel_(ss, body));
      if (body.type === 'lastFuel') return json_(handleGetLastFuel_(ss));
      if (body.type === 'lastLog') return json_(handleGetLastLog_(ss));
      if (body.type === 'options') return json_(handleOptions_(ss));

      // ---------- SUMMARY ----------
      if (body.type === 'summaryCompany')
        return json_(handleSummaryCompany_(ss, body));
      if (body.type === 'summaryFuel')
        return json_(handleSummaryFuel_(ss, body));
      if (body.type === 'summaryDriver')
        return json_(handleSummaryDriver_(ss, body));
      if (body.type === 'summaryShareholder')
        return json_(handleSummaryShareholder_(ss, body));

      // ---------- EXPENSES ----------
      if (body.type === 'expenseOffice')
        return json_(handleAddExpenseOffice_(ss, body));
      if (body.type === 'expenseMaint')
        return json_(handleAddExpenseMaint_(ss, body));
      if (body.type === 'lastOfficeExpense')
        return json_(handleGetLastOfficeExpense_(ss));
      if (body.type === 'lastMaintExpense')
        return json_(handleGetLastMaintExpense_(ss));

      // ---------- VIEW ALL ----------
      if (body.type === 'viewAll')
        return json_(handleViewAll_(ss, body));

      // ---------- CLIENT REPORT (type-based, used by app) ----------
      if (body.type === 'clientList')
        return json_(handleGetClientList_(ss));

      if (body.type === 'clientRecords')
        return json_(handleGetClientRecordsPaged_(ss, body));

      if (body.type === 'appLogsList')
        return json_(handleGetAppLogsPaged_(ss, body));

      // ---------- CALENDAR ----------
      if (body.type === 'calendar')
        return json_(handleCalendarAction_(body));

      // ---------- FCM TOKEN REGISTRATION ----------
      if (body.type === 'registerToken')
        return json_(registerToken_(body.deviceId, body.nickname, body.token, body.calendarId, body.fcmToken));
      if (body.type === 'unregisterToken')
        return json_(unregisterToken_(body.deviceId, body.calendarId));

      // ---------- BORDER CROSSINGS ----------
      if (body.type === 'borderLogs')
        return json_(handleBorderLogs_(ss, body));
      if (body.type === 'borderLog')
        return json_(handleBorderLog_(ss, body));

      // ---------- APP LOGS ----------
      if (body.type === 'appLogNotificationAck')
        return json_(handleAddNotificationAckAppLog_(ss, body));

      return json_({ ok: false, error: 'Unknown type: ' + body.type });
    }

    /***** BRANCH 2: client-report calls using secret + action *****/
    // (Kept for backwards compatibility if you ever call it this way.)
    if (body.action) {
      if (body.secret !== API_SHARED_SECRET) {
        return json_({ ok: false, error: 'Unauthorized' });
      }

      if (body.action === 'getClientList') {
        return json_(handleGetClientList_(ss));
      }

      if (body.action === 'getClientRecords') {
        // NOTE: this returns all records (no pagination), as before
        return json_(handleGetClientRecords_(ss, body));
      }

      return json_({ ok: false, error: 'Unknown action: ' + body.action });
    }

    return json_({ ok: false, error: 'Missing type/action in request' });
  } catch (err) {
    return json_({ ok: false, error: err.message || err.toString() });
  }
}

/** Simple GET */
function doGet() {
  return json_({ ok: true, message: 'Transpolink Web API is alive' });
}

/************ HELPERS ************/

function json_(obj) {
  const normalized = normalizeDatesInResponse_(obj);
  return ContentService.createTextOutput(JSON.stringify(normalized))
    .setMimeType(ContentService.MimeType.JSON);
}

function formatNumber_(v) {
  if (v === '' || v == null) return '';
  if (typeof v === 'number') return v.toFixed(2);
  return String(v);
}

function safeToNumber_(v) {
  if (v === '' || v == null) return 0;
  var n = Number(v);
  return isNaN(n) ? 0 : n;
}

/**
 * Find a column index (1-based) in `headers` by keyword (case-insensitive substring).
 */
function findColumnIndexByKeyword_(headers, keyword, defaultIndex) {
  const kw = keyword.toLowerCase();
  for (let i = 0; i < headers.length; i++) {
    const h = String(headers[i] || '').toLowerCase().trim();
    if (h && h.indexOf(kw) !== -1) {
      return i + 1; // 1-based
    }
  }
  return defaultIndex; // fallback
}

/************ LOGS & FUEL ************/

function getFirstEmptyLogsRow_(sheet) {
  // Append-only mode based on date column B only.
  const firstDataRow = 4;
  const lastUsedDateRow = sheet
    .getRange('B' + sheet.getMaxRows())
    .getNextDataCell(SpreadsheetApp.Direction.UP)
    .getRow();

  if (lastUsedDateRow < firstDataRow) return firstDataRow;
  return lastUsedDateRow + 1;
}

function getFirstEmptyAppLogsRow_(sheet) {
  // Append-only mode based on date column A only.
  const firstDataRow = 3;
  const lastUsedDateRow = sheet
    .getRange('A' + sheet.getMaxRows())
    .getNextDataCell(SpreadsheetApp.Direction.UP)
    .getRow();

  if (lastUsedDateRow < firstDataRow) return firstDataRow;
  return lastUsedDateRow + 1;
}

function getLastUsedRowInColumn_(sheet, startRow, col) {
  const maxRows = sheet.getMaxRows();
  const lastCandidate = sheet
    .getRange(maxRows, col)
    .getNextDataCell(SpreadsheetApp.Direction.UP)
    .getRow();
  return lastCandidate >= startRow ? lastCandidate : startRow - 1;
}

function getNextAppendRowInColumn_(sheet, startRow, col) {
  return getLastUsedRowInColumn_(sheet, startRow, col) + 1;
}

// Only write app-controlled columns; leave formulas (M,N,U,V) intact
function handleAddLog_(ss, body) {
  const sheet = ss.getSheetByName('Logs');
  if (!sheet) return { ok: false, error: 'Logs sheet not found' };

  const rowIndex = getFirstEmptyLogsRow_(sheet);

  const date       = body.date || '';
  const carPlate   = body.carPlate || '';
  const driver     = body.driver || '';
  const byHour     = body.byHour === true || body.byHour === 'true'; // checkbox
  const startTime  = body.startTime || '';
  const endTime    = body.endTime || '';
  const client     = body.client || '';
  const pickup     = body.pickup || '';
  const dropoff    = body.dropoff || '';
  const priceCur   = body.priceCurrency || '';
  const priceVal   = body.price !== undefined && body.price !== '' ? Number(body.price) : '';
  const driverCost = body.driverCost !== undefined && body.driverCost !== '' ? Number(body.driverCost) : '';
  const driverCur  = body.driverCostCurrency || '';
  const tollCost   = body.tollCost !== undefined && body.tollCost !== '' ? Number(body.tollCost) : '';
  const tollCur    = body.tollCostCurrency || '';
  const otherCost  = body.otherCost !== undefined && body.otherCost !== '' ? Number(body.otherCost) : '';
  const otherCur   = body.otherCostCurrency || '';
  const notes      = body.notes || '';
  const outsourced  = body.outsourced === true || body.outsourced === 'true'; // checkbox in A

  // Batch writes to reduce Apps Script RPC overhead; keep formula columns M,N,U,V untouched.
  sheet.getRange(rowIndex, 1, 1, 12).setValues([[
    !!outsourced,
    date,
    carPlate,
    driver,
    byHour,
    startTime,
    endTime,
    client,
    pickup,
    dropoff,
    priceCur,
    priceVal
  ]]);

  sheet.getRange(rowIndex, 15, 1, 6).setValues([[
    driverCost,
    driverCur,
    tollCost,
    tollCur,
    otherCost,
    otherCur
  ]]);

  sheet.getRange(rowIndex, 23, 1, 1).setValues([[notes]]);

  return { ok: true, row: rowIndex };
}

function handleAddNotificationAckAppLog_(ss, body) {
  const sheet = ss.getSheetByName('App Logs');
  if (!sheet) return { ok: false, error: 'App Logs sheet not found' };

  const rowIndex = getFirstEmptyAppLogsRow_(sheet);
  const now = new Date();
  const dateText = Utilities.formatDate(now, MACAU_TZ, 'yyyy-MM-dd');
  const timeText = Utilities.formatDate(now, MACAU_TZ, 'HH:mm:ss');

  const deviceName = String(body.deviceName || '').trim();
  const deviceId = String(body.deviceId || '').trim();
  const message = String(body.message || '').trim();

  // Columns A-E: Date, Time, Device Name, Device ID, Message
  sheet.getRange(rowIndex, 1, 1, 5).setValues([[
    dateText,
    timeText,
    deviceName,
    deviceId,
    message
  ]]);

  return { ok: true, row: rowIndex };
}

function handleGetAppLogsPaged_(ss, body) {
  const sheet = ss.getSheetByName('App Logs');
  if (!sheet) return { ok: false, error: 'App Logs sheet not found' };

  const firstDataRow = 3;
  const page = Math.max(1, Number(body.page || 1));
  const pageSize = Math.max(1, Math.min(100, Number(body.pageSize || 15)));
  const lastRow = getLastUsedRowInColumn_(sheet, firstDataRow, 1);

  if (lastRow < firstDataRow) {
    return {
      ok: true,
      data: {
        logs: [],
        page: page,
        pageSize: pageSize,
        hasMore: false,
        total: 0
      }
    };
  }

  const totalRows = lastRow - firstDataRow + 1;
  const offset = (page - 1) * pageSize;
  if (offset >= totalRows) {
    return {
      ok: true,
      data: {
        logs: [],
        page: page,
        pageSize: pageSize,
        hasMore: false,
        total: totalRows
      }
    };
  }

  const endRow = lastRow - offset;
  const startRow = Math.max(firstDataRow, endRow - pageSize + 1);
  const rowCount = endRow - startRow + 1;
  const values = sheet.getRange(startRow, 1, rowCount, 5).getDisplayValues();
  values.reverse();

  const logs = values.map(function (row) {
    return {
      date: String(row[0] || ''),
      time: String(row[1] || ''),
      deviceName: String(row[2] || ''),
      deviceId: String(row[3] || ''),
      message: String(row[4] || '')
    };
  });

  return {
    ok: true,
    data: {
      logs: logs,
      page: page,
      pageSize: pageSize,
      hasMore: (offset + logs.length) < totalRows,
      total: totalRows
    }
  };
}

function handleAddFuel_(ss, body) {
  const sheet = ss.getSheetByName('FuelLog');
  if (!sheet) return { ok: false, error: 'FuelLog sheet not found' };
  // Append by date column A only (row 2+), ignore other columns.
  const row = getNextAppendRowInColumn_(sheet, 2, 1);

  // Upload receipt (if provided) → URL (Fuel category)
  const receiptUrl = uploadReceiptImageFromBase64_(
    body.receiptImageBase64 || '',
    body.receiptFileName || '',
    body.date || '',
    'fuel'
  );

  const values = [[
    body.date || '',
    body.carPlate || '',
    body.currency || '',
    Number(body.amount || 0),
    body.liters || '',
    '' // placeholder for hyperlink cell
  ]];
  sheet.getRange(row, 1, 1, values[0].length).setValues(values);

  // F column: clickable "Link"
  if (receiptUrl) {
    sheet
      .getRange(row, 6)
      .setFormula('=HYPERLINK("' + receiptUrl + '","Link")');
  }

  return { ok: true, row };
}

function handleGetLastFuel_(ss) {
  const sheet = ss.getSheetByName('FuelLog');
  if (!sheet) return { ok: false, error: 'FuelLog sheet not found' };
  const lastRow = getLastUsedRowInColumn_(sheet, 2, 1); // date column A only
  if (lastRow < 2) return { ok: true, hasData: false };

  // Main data A–E
  const v = sheet.getRange(lastRow, 1, 1, 5).getValues()[0];

  // F: hyperlink formula (get real URL, not just "Link")
  const formula = sheet.getRange(lastRow, 6).getFormula();
  const receiptUrl = extractUrlFromHyperlinkFormula_(formula);

  return {
    ok: true,
    hasData: true,
    row: lastRow,
    fuel: {
      date: v[0],
      carPlate: v[1],
      currency: v[2],
      amount: v[3],
      liters: v[4],
      receiptUrl: receiptUrl
    }
  };
}

function handleOptions_(ss) {
  const s = ss.getSheetByName('Logs');
  if (!s) return { ok: false, error: 'Logs sheet not found' };
  const last = s.getLastRow();
  if (last < 4) return { ok: true, carPlates: [], drivers: [], driversOwn: [] };

  const cache = CacheService.getScriptCache();
  const cacheKey = 'logsOptions:' + s.getSheetId() + ':' + last;
  const cached = cache.get(cacheKey);
  if (cached) {
    try { return JSON.parse(cached); } catch (_) {}
  }

  const carValues = s.getRange(4, 3, last - 3, 1).getValues().flat();
  const driverValues = s.getRange(4, 4, last - 3, 1).getValues().flat();
  const outsourcedFlags = s.getRange(4, 1, last - 3, 1).getValues().flat();

  const carPlates = [...new Set(carValues.filter(v => v))];
  const drivers = [...new Set(driverValues.filter(v => v))];
  const driversOwn = [];
  driverValues.forEach((d, idx) => {
    if (!d) return;
    const flag = outsourcedFlags[idx];
    const isOutsourced = flag === true || flag === 'TRUE';
    if (!isOutsourced && driversOwn.indexOf(d) === -1) {
      driversOwn.push(d);
    }
  });

  const result = { ok: true, carPlates: carPlates, drivers: drivers, driversOwn: driversOwn };
  try { cache.put(cacheKey, JSON.stringify(result), 300); } catch (_) {}
  return result;
}

function handleGetLastLog_(ss) {
  const s = ss.getSheetByName('Logs');
  if (!s) return { ok: false, error: 'Logs sheet not found' };
  const firstDataRow = 4;
  const last = s.getLastRow();
  if (last < firstDataRow) return { ok: true, hasData: false };

  // Append-only fast path: last row should be the latest log row.
  let row = last;
  let r = s.getRange(row, 2, 1, 22).getValues()[0];

  // Self-heal fallback if last row isn't a valid log row.
  if (!r[0]) {
    const lastDateRow = s
      .getRange('B' + s.getMaxRows())
      .getNextDataCell(SpreadsheetApp.Direction.UP)
      .getRow();
    if (lastDateRow < firstDataRow) return { ok: true, hasData: false };
    row = lastDateRow;
    r = s.getRange(row, 2, 1, 22).getValues()[0];
  }

  // format times as HH:mm for the app
  const startTime = formatTimeValue_(r[4]);
  const endTime   = formatTimeValue_(r[5]);

  return {
    ok: true,
    hasData: true,
    row,
    log: {
      date: r[0],
      carPlate: r[1],
      driver: r[2],
      byHour: r[3],
      startTime: startTime,
      endTime: endTime,
      client: r[6],
      pickup: r[7],
      dropoff: r[8],
      priceCurrency: r[9],
      price: r[10],
      driverCost: r[13],
      driverCostCurrency: r[14],
      tollCost: r[15],
      tollCostCurrency: r[16],
      otherCost: r[17],
      otherCostCurrency: r[18],
      notes: r[21]
    }
  };
}

/************ DATE / TIME HELPERS ************/

function normalizeDatesInResponse_(data) {
  // If it's an array, normalize each element
  if (Array.isArray(data)) {
    return data.map(normalizeDatesInResponse_);
  }

  // If it's already a Date, just return it
  if (Object.prototype.toString.call(data) === '[object Date]') {
    return data;
  }

  // If it's an object, walk its keys
  if (data && typeof data === 'object') {
    const out = {};
    for (let key in data) {
      if (!Object.prototype.hasOwnProperty.call(data, key)) continue;

      const value = data[key];
      const lower = String(key).toLowerCase();

      // Only touch keys that look like dates AND whose value is a Date or a string
      if (
        lower.indexOf('date') !== -1 &&
        (
          Object.prototype.toString.call(value) === '[object Date]' ||
          typeof value === 'string'
        )
      ) {
        out[key] = formatDateValue_(value);
      } else {
        out[key] = normalizeDatesInResponse_(value);
      }
    }
    return out;
  }

  // Primitives, leave as-is
  return data;
}

function formatDateValue_(value) {
  if (!value) return value;
  if (Object.prototype.toString.call(value) === '[object Date]')
    return Utilities.formatDate(value, Session.getScriptTimeZone(), 'yyyy-MM-dd');
  if (typeof value === 'string') {
    const t = value.indexOf('T');
    return t > 0 ? value.substring(0, t) : value;
  }
  return value;
}

// format time as HH:mm (no date)
function formatTimeValue_(value) {
  if (!value) return '';

  // If it's a Date object from Sheets
  if (Object.prototype.toString.call(value) === '[object Date]') {
    return Utilities.formatDate(value, Session.getScriptTimeZone(), 'HH:mm');
  }

  // If it's already a string (maybe ISO or "HH:mm")
  if (typeof value === 'string') {
    // Try to parse as Date first
    var d = new Date(value);
    if (!isNaN(d.getTime())) {
      return Utilities.formatDate(d, Session.getScriptTimeZone(), 'HH:mm');
    }

    // If contains 'T', likely "yyyy-mm-ddTHH:MM:SS..."
    var tIdx = value.indexOf('T');
    if (tIdx > 0 && tIdx + 5 <= value.length) {
      return value.substring(tIdx + 1, tIdx + 6);
    }

    // If there's a space before the time, e.g. "2025-11-09 10:00:00"
    var spaceIdx = value.lastIndexOf(' ');
    if (spaceIdx >= 0 && spaceIdx + 5 <= value.length) {
      return value.substr(spaceIdx + 1, 5);
    }

    // Fallback: if it's already short like "10:00", just return it
    return value;
  }

  return String(value);
}

/************ RECEIPT UPLOAD + LINK HELPERS ************/

/**
 * Extract URL from a HYPERLINK() formula.
 */
function extractUrlFromHyperlinkFormula_(formula) {
  if (!formula) return '';
  var f = String(formula);
  var fnIdx = f.toUpperCase().indexOf('HYPERLINK(');
  if (fnIdx < 0) return '';
  var firstQuote = f.indexOf('"', fnIdx);
  if (firstQuote < 0) return '';
  var secondQuote = f.indexOf('"', firstQuote + 1);
  if (secondQuote < 0) return '';
  return f.substring(firstQuote + 1, secondQuote);
}

/**
 * Upload base64-encoded receipt image into the Shared Drive folder
 * and return the file URL. If base64 is empty, returns ''.
 *
 * base64String: "data:image/jpeg;base64,...." OR pure base64
 * originalFileName: optional file name from app
 * dateStr: used to create year subfolder and date prefix on filename
 * category: 'fuel', 'office', 'maint' (for folder routing)
 */
function uploadReceiptImageFromBase64_(base64String, originalFileName, dateStr, category) {
  try {
    if (!base64String) return '';

    // Root receipts folder from Shared Drive
    var rootFolder = DriveApp.getFolderById(RECEIPT_FOLDER_ID);

    // Category → subfolder name under root
    var categoryName = '';
    switch (category) {
      case 'fuel':
        categoryName = 'Fuel Log';
        break;
      case 'office':
        categoryName = 'Office Expenses';
        break;
      case 'maint':
        categoryName = 'Car Maintenance';
        break;
      default:
        categoryName = 'Misc Receipts';
        break;
    }

    var categoryFolder = rootFolder;
    if (categoryName) {
      var catIter = rootFolder.getFoldersByName(categoryName);
      categoryFolder = catIter.hasNext()
        ? catIter.next()
        : rootFolder.createFolder(categoryName);
    }

    // Normalize date → "yyyy-MM-dd"
    var normalizedDate = dateStr ? formatDateValue_(dateStr) : '';
    if (!normalizedDate && dateStr) {
      normalizedDate = dateStr;
    }

    // Year folder under category
    var targetFolder = categoryFolder;
    if (normalizedDate && normalizedDate.length >= 4) {
      var year = normalizedDate.substring(0, 4);
      var yearIter = categoryFolder.getFoldersByName(year);
      targetFolder = yearIter.hasNext()
        ? yearIter.next()
        : categoryFolder.createFolder(year);
    }

    // Strip "data:...;base64," prefix if present
    var pureBase64 = base64String;
    var idx = base64String.indexOf('base64,');
    if (idx !== -1) {
      pureBase64 = base64String.substring(idx + 7);
    }

    var content = Utilities.base64Decode(pureBase64);

    // Decide filename
    var safeName = originalFileName || 'receipt';
    if (safeName.indexOf('.') === -1) {
      safeName += '.jpg';
    }
    // Prefix with date so it's easy to search within the year folder
    if (normalizedDate) {
      safeName = normalizedDate + '_' + safeName;
    }

    var blob = Utilities.newBlob(content, 'image/jpeg', safeName);
    var file = targetFolder.createFile(blob);

    return file.getUrl();
  } catch (err) {
    // If anything fails, don't block the main flow; just return empty
    return '';
  }
}

/************ SUMMARY ************/

function handleSummaryCompany_(ss, body) {
  const s = ss.getSheetByName('Summary');
  if (!s) return { ok: false, error: 'Summary sheet not found' };
  const monthRaw = String(body.month || 'All').trim();
  const monthValue = monthRaw.toLowerCase() === 'all' ? 'All' : (Number(monthRaw) || 'All');
  s.getRange('C2').setValue(Number(body.year) || new Date().getFullYear());
  s.getRange('D2').setValue(body.car || 'All');
  s.getRange('E2').setValue(monthValue);
  SpreadsheetApp.flush();

  let values;
  if (monthValue === 'All') {
    values = s.getRange('B17:F17').getValues()[0];
  } else {
    // Month rows are expected in A5:A16 (1..12). Read matching row B:F.
    const monthNum = Number(monthValue);
    let targetRow = null;
    if (!isNaN(monthNum)) {
      const monthCells = s.getRange('A5:A16').getValues();
      for (let i = 0; i < monthCells.length; i++) {
        if (Number(monthCells[i][0]) === monthNum) {
          targetRow = 5 + i;
          break;
        }
      }
    }

    if (!targetRow) {
      // Fallback for standard layout where month 1 starts at row 5.
      targetRow = 4 + Math.max(1, Math.min(12, Number(monthNum) || 1));
    }
    values = s.getRange(targetRow, 2, 1, 5).getValues()[0];
  }

  const [gross, costNoFuel, fuelCost, totalExpenses, netProfit] = values;
  return {
    ok: true,
    data: {
      gross: formatNumber_(gross),
      costNoFuel: formatNumber_(costNoFuel),
      fuelCost: formatNumber_(fuelCost),
      totalExpenses: formatNumber_(totalExpenses),
      netProfit: formatNumber_(netProfit)
    }
  };
}

function handleSummaryFuel_(ss, body) {
  const s = ss.getSheetByName('Summary');
  if (!s) return { ok: false, error: 'Summary sheet not found' };
  s.getRange('C22').setValue(Number(body.year) || new Date().getFullYear());
  s.getRange('C23').setValue(Number(body.month) || 1);
  s.getRange('C24').setValue(body.car || 'All');
  SpreadsheetApp.flush();
  return { ok: true, data: { fuelCost: formatNumber_(s.getRange('C26').getValue()) } };
}

function handleSummaryDriver_(ss, body) {
  const s = ss.getSheetByName('Summary');
  if (!s) return { ok: false, error: 'Summary sheet not found' };
  s.getRange('C32').setValue(Number(body.year) || new Date().getFullYear());
  s.getRange('C33').setValue(body.driver || 'All');
  SpreadsheetApp.flush();
  const monthly = s.getRange('B36:B47').getValues().map(r => formatNumber_(r[0]));
  const total = s.getRange('B48').getValue();
  return { ok: true, data: { monthly, total: formatNumber_(total) } };
}

function handleSummaryShareholder_(ss, body) {
  const s = ss.getSheetByName('Summary');
  if (!s) return { ok: false, error: 'Summary sheet not found' };
  s.getRange('F32').setValue(Number(body.year) || new Date().getFullYear());
  SpreadsheetApp.flush();
  const monthlyVals = s.getRange('E36:G47').getValues();
  const monthly = monthlyVals.map(r => [formatNumber_(r[0]), formatNumber_(r[1]), formatNumber_(r[2])]);
  const [e, d, n] = s.getRange('E48:G48').getValues()[0];
  return {
    ok: true,
    data: {
      monthly,
      totals: [formatNumber_(e), formatNumber_(d), formatNumber_(n)]
    }
  };
}

/************ EXPENSES ************/

function getFirstEmptyInColumn_(sheet, startRow, col) {
  // Append-only by the target data column.
  return getNextAppendRowInColumn_(sheet, startRow, col);
}

// OFFICE / GENERAL EXPENSES - preserve formula in F
function handleAddExpenseOffice_(ss, body) {
  const s = ss.getSheetByName('Expenses');
  if (!s) return { ok: false, error: 'Expenses sheet not found' };

  const row = getFirstEmptyInColumn_(s, 3, 1); // check col A from row 3

  // Upload receipt (if provided) → URL (Office category)
  const receiptUrl = uploadReceiptImageFromBase64_(
    body.receiptImageBase64 || '',
    body.receiptFileName || '',
    body.date || '',
    'office'
  );

  // A–E (date, category, desc, currency, amount)
  s.getRange(row, 1, 1, 5).setValues([[
    body.date || '',             // A
    body.category || '',         // B
    body.desc || '',             // C
    body.currency || '',         // D
    Number(body.amount || 0)     // E
  ]]);

  // G: notes (skip F which has formula)
  s.getRange(row, 7).setValue(body.notes || '');

  // H: receipt hyperlink ("Link")
  if (receiptUrl) {
    s.getRange(row, 8).setFormula('=HYPERLINK("' + receiptUrl + '","Link")');
  } else {
    s.getRange(row, 8).clearContent();
  }

  return { ok: true, row };
}

// CAR MAINTENANCE EXPENSES - preserve formula in N
function handleAddExpenseMaint_(ss, body) {
  const s = ss.getSheetByName('Expenses');
  if (!s) return { ok: false, error: 'Expenses sheet not found' };

  const row = getFirstEmptyInColumn_(s, 3, 9); // check col I from row 3

  // Upload receipt (if provided) → URL (Maintenance category)
  const receiptUrl = uploadReceiptImageFromBase64_(
    body.receiptImageBase64 || '',
    body.receiptFileName || '',
    body.date || '',
    'maint'
  );

  // I–M (date, plate, category, currency, amount)
  s.getRange(row, 9, 1, 5).setValues([[
    body.date || '',             // I
    body.carPlate || '',         // J
    body.category || '',         // K
    body.currency || '',         // L
    Number(body.amount || 0)     // M
  ]]);

  // O: notes (skip N which has formula)
  s.getRange(row, 15).setValue(body.notes || '');

  // P: receipt hyperlink ("Link")
  if (receiptUrl) {
    s.getRange(row, 16).setFormula('=HYPERLINK("' + receiptUrl + '","Link")');
  } else {
    s.getRange(row, 16).clearContent();
  }

  return { ok: true, row };
}

function handleGetLastOfficeExpense_(ss) {
  const s = ss.getSheetByName('Expenses');
  if (!s) return { ok: false, error: 'Expenses sheet not found' };
  const row = getLastUsedRowInColumn_(s, 3, 1); // office date column A only
  if (row < 3) return { ok: true, hasData: false };

  // A–G base values
  const v = s.getRange(row, 1, 1, 7).getValues()[0];
  // H: formula for hyperlink
  const formula = s.getRange(row, 8).getFormula();
  const receiptUrl = extractUrlFromHyperlinkFormula_(formula);

  return {
    ok: true,
    hasData: true,
    row,
    expense: {
      date: v[0],
      category: v[1],
      desc: v[2],
      currency: v[3],
      amount: v[4],
      mop: v[5],
      notes: v[6],
      receiptUrl: receiptUrl
    }
  };
}

function handleGetLastMaintExpense_(ss) {
  const s = ss.getSheetByName('Expenses');
  if (!s) return { ok: false, error: 'Expenses sheet not found' };
  const row = getLastUsedRowInColumn_(s, 3, 9); // maintenance date column I only
  if (row < 3) return { ok: true, hasData: false };

  // I–O base values
  const v = s.getRange(row, 9, 1, 7).getValues()[0];
  // P: formula for hyperlink
  const formula = s.getRange(row, 16).getFormula();
  const receiptUrl = extractUrlFromHyperlinkFormula_(formula);

  return {
    ok: true,
    hasData: true,
    row,
    expense: {
      date: formatDateValue_(v[0]),
      carPlate: v[1],
      category: v[2],
      currency: v[3],
      amount: v[4],
      mop: v[5],
      notes: v[6],
      receiptUrl: receiptUrl
    }
  };
}

/************ VIEW ALL (Paginated, 25 per page) ************/
function handleViewAll_(ss, body) {
  const pageSize = 25;
  const page = Math.max(1, Number(body.page) || 1);
  const offset = (page - 1) * pageSize;

  const result = { logs: [], fuel: [], expenses: [], hasMore: false };
  let hasMore = false;

  // LOGS
  const logsSheet = ss.getSheetByName('Logs');
  if (logsSheet) {
    const firstDataRow = 4;
    const lastRow = logsSheet.getLastRow();
    if (lastRow >= firstDataRow) {
      const vals = logsSheet.getRange(firstDataRow, 2, lastRow - firstDataRow + 1, 1).getValues();
      const rows = [];
      for (let i = vals.length - 1; i >= 0; i--) if (vals[i][0]) rows.push(firstDataRow + i);
      const slice = rows.slice(offset, offset + pageSize);
      result.logs = slice.map(r => {
        const d = logsSheet.getRange(r, 2, 1, 9).getValues()[0];
        d[0] = formatDateValue_(d[0]);
        return d;
      });
      if (offset + pageSize < rows.length) hasMore = true;
    }
  }

  // FUEL
  const fuelSheet = ss.getSheetByName('FuelLog');
  if (fuelSheet) {
    const firstDataRow = 2;
    const lastRow = fuelSheet.getLastRow();
    if (lastRow >= firstDataRow) {
      const vals = fuelSheet.getRange(firstDataRow, 1, lastRow - firstDataRow + 1, 1).getValues();
      const rows = [];
      for (let i = vals.length - 1; i >= 0; i--) if (vals[i][0]) rows.push(firstDataRow + i);
      const slice = rows.slice(offset, offset + pageSize);
      result.fuel = slice.map(r => {
        const d = fuelSheet.getRange(r, 1, 1, 6).getValues()[0];
        d[0] = formatDateValue_(d[0]);
        return d;
      });
      if (offset + pageSize < rows.length) hasMore = true;
    }
  }

  // EXPENSES
  const expSheet = ss.getSheetByName('Expenses');
  if (expSheet) {
    const firstDataRow = 3;
    const lastRow = expSheet.getLastRow();
    if (lastRow >= firstDataRow) {
      const all = expSheet.getRange(firstDataRow, 1, lastRow - firstDataRow + 1, 16).getValues();
      const valid = all.filter(r => r[0] || r[8]); // office A or maint I
      const reversed = valid.reverse();
      const slice = reversed.slice(offset, offset + pageSize);
      result.expenses = slice.map(r => {
        if (r[0]) r[0] = formatDateValue_(r[0]);
        if (r[8]) r[8] = formatDateValue_(r[8]);
        return r;
      });
      if (offset + pageSize < valid.length) hasMore = true;
    }
  }

  result.hasMore = hasMore;
  return { ok: true, data: result };
}

/*********** CLIENT REPORT API (for ClientScreen) ***********/

/**
 * Return unique client names from Logs client column.
 */
function handleGetClientList_(ss) {
  const logsSheet = ss.getSheetByName('Logs');
  if (!logsSheet) return { ok: false, error: 'Logs sheet not found' };

  const firstDataRow = 4;
  const lastRow = logsSheet.getLastRow();
  if (lastRow < firstDataRow) return { ok: true, clients: [] };

  // Detect client column from header row (row 3)
  const headerRow = 3;
  const lastCol = logsSheet.getLastColumn();
  const headers = logsSheet.getRange(headerRow, 1, 1, lastCol).getValues()[0];
  const clientCol = findColumnIndexByKeyword_(headers, 'client', 8); // fallback H

  const numRows = lastRow - firstDataRow + 1;
  const values = logsSheet.getRange(firstDataRow, clientCol, numRows, 1).getValues();

  const nameSet = {};
  values.forEach(function (row) {
    const name = (row[0] || '').toString().trim();
    if (name) nameSet[name] = true;
  });

  const clients = Object.keys(nameSet).sort();
  return { ok: true, clients: clients };
}

/**
 * Return all log rows for a given client, mapped into records for ClientScreen.
 * Expects body.client (string).
 * This returns the FULL list (no paging) and is then wrapped by handleGetClientRecordsPaged_.
 */
function handleGetClientRecords_(ss, body) {
  const logsSheet = ss.getSheetByName('Logs');
  if (!logsSheet) return { ok: false, error: 'Logs sheet not found' };

  const clientName = (body.client || '').toString().trim();
  if (!clientName) return { ok: true, records: [] };

  const firstDataRow = 4;
  const lastRow = logsSheet.getLastRow();
  if (lastRow < firstDataRow) return { ok: true, records: [] };

  const numRows = lastRow - firstDataRow + 1;

  // Detect client column from header row (row 3)
  const headerRow = 3;
  const lastCol = logsSheet.getLastColumn();
  const headers = logsSheet.getRange(headerRow, 1, 1, lastCol).getValues()[0];
  const clientCol = findColumnIndexByKeyword_(headers, 'client', 8); // fallback H

  // Read client column separately so we are correct even if B..W mapping shifts
  const clientColValues = logsSheet.getRange(firstDataRow, clientCol, numRows, 1).getValues();

  // Read B..W (22 columns) for the numeric + text details (this matches handleGetLastLog_)
  const rows = logsSheet.getRange(firstDataRow, 2, numRows, 22).getValues();

  const records = [];
  const searchLower = clientName.toLowerCase();

  for (let i = 0; i < rows.length; i++) {
    const clientCell = (clientColValues[i][0] || '').toString().trim();
    if (!clientCell) continue;

    if (clientCell.toLowerCase() !== searchLower) continue;

    const r = rows[i];

    // Column E is byHour checkbox in sheet; treat truthy as "Check" flag
    const byHourChecked = !!r[3];

    const date = formatDateValue_(r[0]); // B
    const client = clientCell;

    const priceCurrency = r[9];  // within B..W
    const priceVal = r[10];
    const grossRaw = r[12];      // column N

    // Read sheet-calculated totals (U) and profit (V) instead of re-computing
    const totalCostVal = safeToNumber_(r[19]); // column U
    const profitRaw    = r[20];                // column V

    let priceDisplay = '';
    if (priceVal !== '' && priceVal != null) {
      priceDisplay = formatNumber_(priceVal) + (priceCurrency ? (' ' + priceCurrency) : '');
    }

    let totalCostDisplay = '';
    if (totalCostVal !== 0) {
      totalCostDisplay = formatNumber_(totalCostVal) + ' MOP';
    }

    let grossDisplay = '';
    if (grossRaw !== null && grossRaw !== undefined) {
      const grossStr = String(grossRaw).trim();
      if (grossStr.length > 0) {
        const grossNum = Number(grossRaw);
        grossDisplay = isNaN(grossNum)
          ? grossStr
          : (formatNumber_(grossNum) + ' MOP');
      }
    }

    let profitDisplay = '';
    if (profitRaw !== null && profitRaw !== undefined) {
      const profitStr = String(profitRaw).trim();
      if (profitStr.length > 0) {
        const profitVal = safeToNumber_(profitRaw);
        profitDisplay = formatNumber_(profitVal) + ' MOP';
      }
    }

    // format times as HH:mm for the app
    const startTime = formatTimeValue_(r[4] || '');
    const endTime   = formatTimeValue_(r[5] || '');

    records.push({
      date: date,
      clientName: client,
      priceDisplay: priceDisplay,
      grossDisplay: grossDisplay,
      totalCostDisplay: totalCostDisplay,
      profitDisplay: profitDisplay,
      startTime: startTime,
      endTime:   endTime,
      pickup:    r[7] || '',
      dropoff:   r[8] || '',
      byHour:    byHourChecked
    });
  }

  // sort newest first by date string (yyyy-MM-dd)
  records.sort(function (a, b) {
    if (a.date === b.date) return 0;
    return a.date < b.date ? 1 : -1;
  });

  return { ok: true, records: records };
}

/**
 * Paging wrapper for client records.
 * This is what the Android app calls with type = "clientRecords".
 */
function handleGetClientRecordsPaged_(ss, body) {
  const full = handleGetClientRecords_(ss, body);
  if (!full.ok) return full;

  const all = full.records || [];
  const pageSize = Number(body.pageSize) || 25;
  const page = Math.max(1, Number(body.page) || 1);
  const offset = (page - 1) * pageSize;

  const slice = all.slice(offset, offset + pageSize);
  const hasMore = offset + pageSize < all.length;

  return {
    ok: true,
    data: {
      records: slice,
      hasMore: hasMore
    }
  };
}

/*********** CALENDAR BOOKING SUPPORT (TRANSPOLINK) ***********/

/**
 * Main dispatcher for calendar-related actions.
 *
 * Expected request body pattern:
 *
 * {
 *   token: "Abcd1234",
 *   type: "calendar",
 *   mode: "list" | "create" | "update" | "cancel" | "delete",
 *   dateFrom: "YYYY-MM-DD",   // for mode=list
 *   dateTo: "YYYY-MM-DD",     // for mode=list
 *   includeHolidays: true|false,
 *   eventId: "...",           // for update / cancel / delete
 *   booking: { ... }          // for create / update
 * }
 */
function handleCalendarAction_(body) {
  ensureOneTimeBookingTitleMigration_();
  var mode = body.mode;

  if (!BOOKING_CALENDAR_ID) {
    return { ok: false, error: 'BOOKING_CALENDAR_ID not configured' };
  }

  if (mode === 'list') {
    var dateFrom = body.dateFrom;
    var dateTo   = body.dateTo || body.dateFrom;
    var includeHolidays = !!body.includeHolidays;

    var events = listCalendarEvents_(dateFrom, dateTo, includeHolidays);
    return { ok: true, events: events };
  }

  if (mode === 'create') {
    var bookingCreate = body.booking;
    if (!bookingCreate || !bookingCreate.date) {
      return { ok: false, error: 'Missing booking or booking.date' };
    }
    var event = createCalendarBooking_(bookingCreate);
    return { ok: true, eventId: event.getId() };
  }

  if (mode === 'update') {
    if (!body.eventId || !body.booking) {
      return { ok: false, error: 'Missing eventId or booking for update' };
    }
    var updated = updateCalendarBooking_(body.eventId, body.booking, body.calendarId);
    return { ok: true, eventId: updated.getId() };
  }

  if (mode === 'cancel') {
    if (!body.eventId) {
      return { ok: false, error: 'Missing eventId for cancel' };
    }
    var cancelled = cancelCalendarBooking_(body.eventId, body.calendarId);
    return { ok: true, eventId: cancelled.getId() };
  }

  if (mode === 'delete') {
    if (!body.eventId) {
      return { ok: false, error: 'Missing eventId for delete' };
    }
    deleteCalendarBooking_(body.eventId, body.calendarId);
    return { ok: true, deleted: true };
  }

  if (mode === 'flightStatus') {
    if (!body.eventId) {
      return { ok: false, error: 'Missing eventId for flightStatus' };
    }

    var found = findCalendarEventById_(body.eventId, body.calendarId);
    if (!found || !found.event) {
      return { ok: false, error: 'Event not found for flightStatus' };
    }

    var ev = found.event;
    var meta = extractBookingMetaFromDescription_(ev.getDescription()) || {};
    var postCheckpointId = 'after_arrival_' + FLIGHT_POST_ARRIVAL_MINUTES + 'm';
    var postMapKey = flightCheckpointKey_(body.eventId, postCheckpointId);
    var checkpointMap = getFlightCheckpointMap_();
    var etaStateMap = getFlightEtaStateMap_();
    var trackingCompleted = String(meta.flightLiveStatus || '').trim().toLowerCase() === 'arrived'
      || !!checkpointMap[postMapKey]
      || !!(etaStateMap[body.eventId] && etaStateMap[body.eventId].arrivedDone);

    if (trackingCompleted) {
      return {
        ok: true,
        flight: {
          hasData: !!(meta.flightLiveArrivalTime || meta.flightLiveScheduledArrivalTime),
          noDataReason: null,
          liveArrivalTimeIso: meta.flightLiveArrivalTime || null,
          liveArrivalTimeMacau: formatLiveArrivalMacau_(meta.flightLiveArrivalTime),
          scheduledArrivalTimeIso: meta.flightLiveScheduledArrivalTime || null,
          scheduledArrivalTimeMacau: formatLiveArrivalMacau_(meta.flightLiveScheduledArrivalTime),
          punctuality: meta.flightLivePunctuality || null,
          delayMinutes: null,
          statusText: meta.flightLiveStatus || 'Arrived',
          updatedAtIso: null,
          updatedAtMacau: meta.flightLiveArrivalUpdatedAt || null,
          checkedAtIso: new Date().toISOString(),
          checkedAtMacau: formatDateMacau_(new Date(), 'yyyy-MM-dd HH:mm')
        }
      };
    }
    var statusResult = getLiveFlightStatusForMeta_(meta, false);

    if (statusResult.ok && statusResult.hasData) {
      applyLiveFlightStatusToMeta_(meta, statusResult);
      if (isArrivalCheckpointReached_(statusResult, new Date()) || shouldForceArrivalByBookingTime_(meta, new Date())) {
        meta.flightLiveStatus = 'Arrived';
        meta.flightLiveArrivalUpdatedAt = nowMacauDateTime_();
        checkpointMap[postMapKey] = Date.now();
        if (!etaStateMap[body.eventId]) etaStateMap[body.eventId] = {};
        etaStateMap[body.eventId].arrivedDone = true;
        etaStateMap[body.eventId].updatedAtMs = Date.now();
        saveFlightCheckpointMap_(checkpointMap);
        saveFlightEtaStateMap_(etaStateMap);
      }
      ev.setDescription(buildDescriptionFromMeta_(meta));
    }

    return {
      ok: true,
      flight: {
        hasData: !!(statusResult && statusResult.hasData),
        noDataReason: (statusResult && statusResult.noDataReason) || null,
        liveArrivalTimeIso: (statusResult && statusResult.liveArrivalTimeIso) || null,
        liveArrivalTimeMacau: (statusResult && statusResult.liveArrivalTimeMacau) || null,
        scheduledArrivalTimeIso: (statusResult && statusResult.scheduledArrivalTimeIso) || null,
        scheduledArrivalTimeMacau: (statusResult && statusResult.scheduledArrivalTimeMacau) || null,
        punctuality: (statusResult && statusResult.punctuality) || null,
        delayMinutes: (statusResult && statusResult.delayMinutes),
        statusText: (meta && meta.flightLiveStatus) || (statusResult && statusResult.statusText) || null,
        updatedAtIso: (statusResult && statusResult.updatedAtIso) || null,
        updatedAtMacau: (statusResult && statusResult.updatedAtMacau) || null,
        checkedAtIso: new Date().toISOString(),
        checkedAtMacau: formatDateMacau_(new Date(), 'yyyy-MM-dd HH:mm')
      }
    };
  }

  return { ok: false, error: 'Unknown calendar mode: ' + mode };
}

/**
 * List events in Transpolink Booking calendar (and optional holiday calendar)
 * between dateFrom and dateTo inclusive (YYYY-MM-DD).
 */
function listCalendarEvents_(dateFromStr, dateToStr, includeHolidays) {
  var range = buildDateRange_(dateFromStr, dateToStr);
  var start = range.start;
  var end   = range.end;

  var calendarDefs = [
    { key: 'main', id: BOOKING_CALENDAR_ID },
    { key: 'website', id: WEBSITE_BOOKING_CALENDAR_ID }
  ];

  var result = [];

  calendarDefs.forEach(function (def) {
    if (!def.id) return;
    var cal = CalendarApp.getCalendarById(def.id);
    if (!cal) return;

    var evs = cal.getEvents(start, end);
    for (var i = 0; i < evs.length; i++) {
      var ev = evs[i];
      var meta = extractBookingMetaFromDescription_(ev.getDescription());
      if (!meta) meta = {};
      meta.calendarId = def.key;
      var isCancelled = meta && meta.status === 'CANCELLED';

      // Force color for website calendar
      var color = ev.getColor();
      if (def.key === 'website') {
        color = CalendarApp.EventColor.YELLOW;
      }

      result.push({
        id: ev.getId(),
        title: ev.getTitle(),
        start: ev.getStartTime().toISOString(),
        end: ev.getEndTime().toISOString(),
        isAllDay: ev.isAllDayEvent(),
        color: color,
        isHoliday: false,
        isCancelled: !!isCancelled,
        meta: meta
      });
    }
  });

  // Holidays stay the same
  if (includeHolidays && HOLIDAY_CALENDAR_ID) {
    var hCal = CalendarApp.getCalendarById(HOLIDAY_CALENDAR_ID);
    if (hCal) {
      var hEvs = hCal.getEvents(start, end);
      for (var j = 0; j < hEvs.length; j++) {
        var hv = hEvs[j];
        result.push({
          id: hv.getId(),
          title: hv.getTitle(),
          start: hv.getStartTime().toISOString(),
          end: hv.getEndTime().toISOString(),
          isAllDay: hv.isAllDayEvent(),
          color: hv.getColor(),
          isHoliday: true,
          isCancelled: false,
          meta: null
        });
      }
    }
  }

  return result;
}

/**
 * Create a new booking event in the booking calendar.
 */
function createCalendarBooking_(booking) {
  var calendarKey = booking.calendarId || 'main';
  var calendarId = calendarKey === 'website' ? WEBSITE_BOOKING_CALENDAR_ID : BOOKING_CALENDAR_ID;
  var cal = calendarId ? CalendarApp.getCalendarById(calendarId) : null;
  if (!cal) {
    throw new Error('Booking calendar not found for key: ' + calendarKey);
  }

  var dateStr = booking.date;
  var tripType = booking.tripType || 'one_way'; // "one_way" or "by_hour"
  // normalize variants from app
  if (tripType === 'by hour') tripType = 'by_hour';
  if (tripType === 'one way') tripType = 'one_way';
  var ownOrOutsource = booking.ownOrOutsource || 'own'; // "own" or "outsourced"
  var carPlate = booking.carPlate || '';
  var driver = booking.driver || '';
  var clientName = booking.clientName || '';
  var status = booking.status || 'ACTIVE';
  var price = booking.price || '';
  var carCount = normalizeCarCount_(booking.carCount);
  var colorName = booking.colorName || '';
  var editorNickname = booking.editorNickname || 'Unknown Device';

  var title = buildBookingTitle_(
    booking.date,
    booking.startTime,
    booking.pickupAirportLocation || booking.pickup,
    booking.extraStops,
    booking.dropoff,
    clientName,
    carPlate,
    price,
    booking.priceCurrency || 'HKD',
    carCount,
    booking.paymentStatus || 'Not Paid',
    booking.flightNo,
    status
  );

  var startTime = booking.startTime || '';
  var endTime = booking.endTime || '';

  var event;
  if (!startTime) {
    // All-day TBA booking
    var d = toDateAt_(dateStr, '00:00');
    event = cal.createAllDayEvent(title, d);
  } else {
    var start = toDateAt_(dateStr, startTime);
    var end;

    if (tripType === 'by_hour') {
      if (endTime) {
        end = toDateAt_(dateStr, endTime);
        if (end.getTime() <= start.getTime()) {
          // Cross midnight → next day
          end = new Date(end.getTime() + 24 * 60 * 60 * 1000);
        }
      } else {
        // Default 1 hour if end missing
        end = new Date(start.getTime() + 60 * 60 * 1000);
      }
    } else {
      // One-way: default 1 hour duration
      end = new Date(start.getTime() + 60 * 60 * 1000);
    }

    event = cal.createEvent(title, start, end);
  }

  // Location: pickup or startLocation
  var location = booking.pickup || booking.startLocation || '';
  if (location) {
    event.setLocation(location);
  }

  // Color is manually selected in app; fallback keeps legacy mapping.
  var color = getBookingColor_(colorName);
  if (!color) {
    color = calendarKey === 'website'
      ? CalendarApp.EventColor.YELLOW
      : getCarColor_(carPlate);
  }
  if (color) {
    event.setColor(color);
  }

  // Build metadata and description
  var meta = {
    ownOrOutsource: ownOrOutsource,
    date: dateStr,
    tripType: tripType,
    startTime: startTime,
    endTime: endTime,
    carPlate: carPlate,
    driver: driver,
    pickup: booking.pickup || '',
    dropoff: booking.dropoff || '',
    startLocation: booking.startLocation || '',
    clientName: clientName,
    clientPhone: booking.clientPhone || '',
    notes: booking.notes || '',
    status: status,
    price: price,
    priceCurrency: booking.priceCurrency || 'HKD',
    carCount: carCount,
    bookingSource: booking.bookingSource || '',
    paymentStatus: booking.paymentStatus || 'Not Paid',
    isAirportTransfer: !!booking.isAirportTransfer,
    flightNo: booking.flightNo || '',
    pickupAirportLocation: booking.pickupAirportLocation || '',
    flightLiveArrivalTime: '',
    flightLiveScheduledArrivalTime: '',
    flightLiveArrivalUpdatedAt: '',
    flightLiveStatus: '',
    flightLivePunctuality: '',
    flightLiveLastCheckedAt: '',
    flightLiveNoDataReason: '',
    flightLiveLastError: '',
    extraStops: Array.isArray(booking.extraStops) ? booking.extraStops.filter(function (s) { return !!s; }) : [],
    colorName: colorName,
    auditHistory: [buildAuditLine_(editorNickname, 'Created')],
    lastEditedBy: editorNickname,
    lastEditedAt: new Date().toISOString(),
    calendarId: calendarKey
  };

  var desc = buildDescriptionFromMeta_(meta);
  event.setDescription(desc);

  maybeRefreshLiveFlightStatusAfterSave_(event, meta);

  return event;
}

/**
 * Update an existing booking event.
 */
function updateCalendarBooking_(eventId, booking, calendarKeyOptional) {
  var calendarKey = calendarKeyOptional || booking.calendarId || booking.calendar || 'main';
  var calendarId = calendarKey === 'website' ? WEBSITE_BOOKING_CALENDAR_ID : BOOKING_CALENDAR_ID;
  var cal = calendarId ? CalendarApp.getCalendarById(calendarId) : null;
  if (!cal) {
    throw new Error('Booking calendar not found for key: ' + calendarKey);
  }

  var ev = cal.getEventById(eventId);
  if (!ev) {
    throw new Error('Event not found: ' + eventId + ' for calendar key ' + calendarKey);
  }

  var existingMeta = extractBookingMetaFromDescription_(ev.getDescription()) || {};
  var hasMeaningfulChanges = hasMeaningfulBookingChanges_(existingMeta, booking);
  for (var key in booking) {
    if (booking.hasOwnProperty(key)) {
      existingMeta[key] = booking[key];
    }
  }

  var meta = existingMeta;
  meta.calendarId = calendarKey;

  var dateStr = meta.date || booking.date;
  if (!dateStr) {
    var startDate = ev.getStartTime();
    dateStr = startDate.getFullYear() + '-' + pad2_(startDate.getMonth() + 1) + '-' + pad2_(startDate.getDate());
    meta.date = dateStr;
  }

  var tripType = meta.tripType || 'one_way';
  var carPlate = meta.carPlate || '';
  var clientName = meta.clientName || '';
  var status = meta.status || 'ACTIVE';
  var price = meta.price || booking.price || '';
   var carCount = normalizeCarCount_(meta.carCount || booking.carCount);
   var editorNickname = String(booking.editorNickname || '').trim();

  var title = buildBookingTitle_(
    dateStr,
    meta.startTime,
    meta.pickupAirportLocation || meta.pickup || '',
    meta.extraStops,
    meta.dropoff || '',
    clientName,
    carPlate,
    price,
    meta.priceCurrency || booking.priceCurrency || 'HKD',
    carCount,
    meta.paymentStatus || booking.paymentStatus || 'Not Paid',
    meta.flightNo || '',
    status
  );

  if (!meta.startTime) {
     var d = toDateAt_(dateStr, '00:00');
     ev.deleteEvent();
     ev = cal.createAllDayEvent(title, d);
   } else {
     var start = toDateAt_(dateStr, meta.startTime);
     var end;
     if (tripType === 'by_hour') {
       if (meta.endTime) {
         end = toDateAt_(dateStr, meta.endTime);
         if (end.getTime() <= start.getTime()) {
           end = new Date(end.getTime() + 24 * 60 * 60 * 1000);
         }
       } else {
         end = new Date(start.getTime() + 60 * 60 * 1000);
       }
     } else {
       end = new Date(start.getTime() + 60 * 60 * 1000);
     }
     ev.setTime(start, end);
   }

   var location = meta.pickup || meta.startLocation || '';
   if (location) {
     ev.setLocation(location);
   }

   var color = getBookingColor_(meta.colorName || booking.colorName || '');
   if (!color) {
     color = calendarKey === 'website'
      ? CalendarApp.EventColor.YELLOW
      : getCarColor_(carPlate);
   }
   if (color) {
     ev.setColor(color);
   }

   meta.price = price;
   meta.carCount = carCount;
   if (!meta.priceCurrency) meta.priceCurrency = booking.priceCurrency || 'HKD';
   if (!meta.paymentStatus) meta.paymentStatus = booking.paymentStatus || 'Not Paid';
   if (!meta.bookingSource) meta.bookingSource = booking.bookingSource || '';
   if (!Array.isArray(meta.extraStops)) meta.extraStops = [];
   if (!Array.isArray(meta.auditHistory)) meta.auditHistory = [];
   if (hasMeaningfulChanges && shouldRecordManualUpdateAudit_(booking, editorNickname)) {
     meta.auditHistory.push(buildAuditLine_(editorNickname, 'Updated'));
     meta.lastEditedBy = editorNickname;
     meta.lastEditedAt = new Date().toISOString();
   }
   var desc = buildDescriptionFromMeta_(meta);
   ev.setDescription(desc);
   ev.setTitle(title);

   maybeRefreshLiveFlightStatusAfterSave_(ev, meta);

   return ev;
}

function shouldRecordManualUpdateAudit_(booking, editorNickname) {
  var who = String(editorNickname || '').trim().toLowerCase();
  if (!who || who === 'unknown device' || who === 'system api') return false;
  return !isFlightAutoUpdatePatch_(booking);
}

function hasMeaningfulBookingChanges_(existingMeta, booking) {
  var oldMeta = existingMeta || {};
  var patch = booking || {};
  var keys = Object.keys(patch);
  if (!keys.length) return false;

  for (var i = 0; i < keys.length; i++) {
    var k = keys[i];
    // Transport-level fields should not count as booking edits.
    if (k === 'editorNickname') continue;

    var oldVal = oldMeta[k];
    var newVal = patch[k];
    if (!bookingValuesEqualForAudit_(k, oldVal, newVal)) {
      return true;
    }
  }
  return false;
}

function bookingValuesEqualForAudit_(key, oldVal, newVal) {
  if (key === 'extraStops') {
    return normalizeStopsForAudit_(oldVal).join('||') === normalizeStopsForAudit_(newVal).join('||');
  }
  if (key === 'isAirportTransfer') {
    return !!oldVal === !!newVal;
  }
  if (key === 'carCount') {
    return normalizeCarCount_(oldVal) === normalizeCarCount_(newVal);
  }
  if (key === 'tripType') {
    return normalizeTripTypeForAudit_(oldVal) === normalizeTripTypeForAudit_(newVal);
  }
  if (key === 'calendarId') {
    return normalizeCalendarIdForAudit_(oldVal) === normalizeCalendarIdForAudit_(newVal);
  }
  return normalizeTextForAudit_(oldVal) === normalizeTextForAudit_(newVal);
}

function normalizeStopsForAudit_(value) {
  if (!Array.isArray(value)) return [];
  var out = [];
  for (var i = 0; i < value.length; i++) {
    var v = String(value[i] || '').trim();
    if (v) out.push(v);
  }
  return out;
}

function normalizeTripTypeForAudit_(value) {
  var v = String(value || '').trim().toLowerCase();
  if (v === 'by hour') return 'by_hour';
  if (v === 'one way') return 'one_way';
  return v;
}

function normalizeCalendarIdForAudit_(value) {
  var v = String(value || '').trim().toLowerCase();
  return v === 'website' ? 'website' : 'main';
}

function normalizeTextForAudit_(value) {
  return String(value == null ? '' : value).trim();
}

function isFlightAutoUpdatePatch_(booking) {
  var b = booking || {};
  var keys = Object.keys(b);
  if (!keys.length) return false;
  var autoKeys = {
    flightLiveArrivalTime: true,
    flightLiveScheduledArrivalTime: true,
    flightLiveArrivalUpdatedAt: true,
    flightLiveStatus: true,
    flightLivePunctuality: true,
    flightLiveLastCheckedAt: true,
    flightLiveNoDataReason: true,
    flightLiveLastError: true,
    flightNo: true,
    pickupAirportLocation: true,
    isAirportTransfer: true,
    calendarId: true,
    editorNickname: true
  };
  for (var i = 0; i < keys.length; i++) {
    if (!autoKeys[keys[i]]) return false;
  }
  return true;
}

/**
 * Mark booking as cancelled but keep it editable.
 */
function cancelCalendarBooking_(eventId, calendarKeyOptional) {
  var calendarKey = calendarKeyOptional || 'main';
  var calendarId = calendarKey === 'website' ? WEBSITE_BOOKING_CALENDAR_ID : BOOKING_CALENDAR_ID;
  var cal = calendarId ? CalendarApp.getCalendarById(calendarId) : null;
  if (!cal) {
    throw new Error('Booking calendar not found for key: ' + calendarKey);
  }

  var ev = cal.getEventById(eventId);
  if (!ev) {
    throw new Error('Event not found: ' + eventId + ' for calendar key ' + calendarKey);
  }

  var meta = extractBookingMetaFromDescription_(ev.getDescription()) || {};
  meta.status = 'CANCELLED';
  meta.calendarId = calendarKey;

  var title = ev.getTitle();
  if (title.indexOf('[CANCELLED] ') !== 0) {
    title = '[CANCELLED] ' + title;
  }

  ev.setTitle(title);
  ev.setDescription(buildDescriptionFromMeta_(meta));

  return ev;
}

/**
 * Permanently delete a booking event.
 */
function deleteCalendarBooking_(eventId, calendarKeyOptional) {
  var calendarKey = calendarKeyOptional || 'main';
  var calendarId = calendarKey === 'website' ? WEBSITE_BOOKING_CALENDAR_ID : BOOKING_CALENDAR_ID;
  var cal = calendarId ? CalendarApp.getCalendarById(calendarId) : null;
  if (!cal) {
    throw new Error('Booking calendar not found for key: ' + calendarKey);
  }

  var ev = cal.getEventById(eventId);
  if (ev) {
    ev.deleteEvent();
  }
}

/*********** HELPER FUNCTIONS FOR CALENDAR ***********/

function buildDateRange_(fromStr, toStr) {
  // inclusive from, inclusive to
  var start = toDateAt_(fromStr, '00:00');
  var end   = toDateAt_(toStr, '23:59');
  return { start: start, end: end };
}

/**
 * Convert "YYYY-MM-DD" + "HH:mm" to Date in script timezone.
 */
function toDateAt_(dateStr, timeStr) {
  var parts = dateStr.split('-');
  var year = parseInt(parts[0], 10);
  var month = parseInt(parts[1], 10) - 1; // zero-based
  var day = parseInt(parts[2], 10);

  var tParts = timeStr.split(':');
  var hour = parseInt(tParts[0], 10);
  var min = parseInt(tParts[1], 10);

  return new Date(year, month, day, hour, min, 0, 0);
}

function pad2_(n) {
  return (n < 10 ? '0' : '') + n;
}

/**
 * Build the calendar event title based on booking info.
 */
function buildBookingTitle_(dateStr, startTime, pickup, extraStops, dropoff, clientName, carPlate, price, priceCurrency, carCount, paymentStatus, flightNo, status) {
  // dateStr is yyyy-MM-dd, convert to dd/MM
  var dateLabel = '';
  if (dateStr) {
    var parts = dateStr.split('-');
    if (parts.length === 3) {
      dateLabel = parts[2] + '/' + parts[1];
    } else {
      dateLabel = dateStr;
    }
  }
  var timeLabel = startTime || '';
  var pickupPart = String(pickup || '').trim();
  var stopParts = Array.isArray(extraStops) ? extraStops.filter(function (s) { return !!String(s || '').trim(); }) : [];
  var dropPart = String(dropoff || '').trim();
  var routeParts = [];
  if (pickupPart) routeParts.push(pickupPart);
  stopParts.forEach(function (s) { routeParts.push(String(s).trim()); });
  if (dropPart) routeParts.push(dropPart);
  var routeText = routeParts.join(' - ');
  var clientPart = clientName ? (' (' + clientName + ')') : '';
  var platePart = carPlate ? (' ' + carPlate) : '';
  var flightPart = String(flightNo || '').trim();
  var amount = String(price || '').trim();
  var currency = String(priceCurrency || '').trim().toUpperCase();
  var multiCar = normalizeCarCount_(carCount);
  var carPart = multiCar > 1 ? (' x' + multiCar) : '';
  var pricePart = amount ? (' ' + amount + currency + carPart) : '';
  var paymentPart = normalizePaymentStatusForTitle_(paymentStatus);

  var segments = [];
  if (dateLabel) segments.push(dateLabel);
  if (timeLabel) segments.push(timeLabel);
  if (flightPart) segments.push(flightPart);
  if (routeText) segments.push(routeText);

  var base = segments.join(' ');
  base += clientPart + platePart + pricePart + paymentPart;

  if (status === 'CANCELLED') {
    return '[CANCELLED] ' + base;
  }
  return base;
}

function normalizePaymentStatusForTitle_(status) {
  var s = String(status || '').trim().toLowerCase();
  if (!s) return '';
  if (s === 'paid') return ' PAID';
  if (s === 'portion pay' || s === 'partially pay' || s === 'partial pay') return ' PARTIALLY PAY';
  if (s === 'not paid' || s === 'not pay') return ' NOT PAY';
  return ' ' + String(status || '').trim().toUpperCase();
}

function buildBookingTitleFromMeta_(meta) {
  var m = meta || {};
  return buildBookingTitle_(
    m.date || '',
    m.startTime || '',
    m.pickupAirportLocation || m.pickup || '',
    m.extraStops,
    m.dropoff || '',
    m.clientName || '',
    m.carPlate || '',
    m.price || '',
    m.priceCurrency || 'HKD',
    m.carCount || 1,
    m.paymentStatus || 'Not Paid',
    m.flightNo || '',
    m.status || ''
  );
}

function normalizeCarCount_(value) {
  var n = Number(value);
  if (isNaN(n) || n < 1) return 1;
  return Math.floor(n);
}

function ensureOneTimeBookingTitleMigration_() {
  var props = PropertiesService.getScriptProperties();
  if (props.getProperty(BOOKING_TITLE_MIGRATION_PROP) === '1') return;

  var now = new Date();
  var from = new Date(now.getTime() - 365 * 24 * 60 * 60 * 1000);
  var to = new Date(now.getTime() + 365 * 24 * 60 * 60 * 1000);
  var defs = [
    { id: BOOKING_CALENDAR_ID },
    { id: WEBSITE_BOOKING_CALENDAR_ID }
  ];

  defs.forEach(function (def) {
    if (!def.id) return;
    var cal = CalendarApp.getCalendarById(def.id);
    if (!cal) return;
    var events = cal.getEvents(from, to);
    events.forEach(function (ev) {
      var meta = extractBookingMetaFromDescription_(ev.getDescription()) || {};
      if (!meta.date) return;
      var nextTitle = buildBookingTitleFromMeta_(meta);
      if (!nextTitle) return;
      if (ev.getTitle() !== nextTitle) {
        ev.setTitle(nextTitle);
      }
    });
  });

  props.setProperty(BOOKING_TITLE_MIGRATION_PROP, '1');
}

function getCarColor_(carPlate) {
  var plate = (carPlate || '').toUpperCase().trim();
  switch (plate) {
    case 'AC-31-25':
      return CalendarApp.EventColor.RED;
    case 'AA-70-52':
      return CalendarApp.EventColor.BLUE;
    case 'AB-87-38':
      return CalendarApp.EventColor.GREEN;
    default:
      return CalendarApp.EventColor.YELLOW;
  }
}

function getBookingColor_(colorName) {
  var name = String(colorName || '').trim().toLowerCase();
  switch (name) {
    case 'blue':
      // Google Calendar "Peacock" color.
      return CalendarApp.EventColor.CYAN;
    case 'orange':
      return CalendarApp.EventColor.ORANGE;
    case 'green':
      return CalendarApp.EventColor.GREEN;
    case 'grey':
    case 'gray':
      return CalendarApp.EventColor.GRAY;
    default:
      return null;
  }
}

function buildAuditLine_(actor, action) {
  var who = String(actor || 'Unknown Device').trim() || 'Unknown Device';
  var whenStr = Utilities.formatDate(new Date(), Session.getScriptTimeZone(), 'yyyy-MM-dd HH:mm');
  return action + ' by ' + who + ' at ' + whenStr;
}

/**
 * Store metadata as JSON in the description with a marker.
 */
function buildDescriptionFromMeta_(meta) {
  var lines = [];
  var notes = String(meta && meta.notes ? meta.notes : '').trim();
  if (notes) {
    lines.push(notes);
    for (var i = 0; i < 5; i++) lines.push('');
  } else {
    for (var j = 0; j < 4; j++) lines.push('');
  }

  lines.push('--- Transpolink Script Info ---');
  lines.push('Date: ' + (meta.date || '-'));
  lines.push('Start Time: ' + (meta.startTime || '-'));
  lines.push('End Time: ' + (meta.endTime || '-'));
  lines.push('Airport Transfer: ' + (meta.isAirportTransfer ? 'Yes' : 'No'));
  lines.push('Flight No.: ' + (meta.flightNo || '-'));
  lines.push('Live Arrival Time: ' + (meta.flightLiveArrivalTime || '-'));
  lines.push('Live Scheduled Arrival Time: ' + (meta.flightLiveScheduledArrivalTime || '-'));
  lines.push('Live Arrival Punctuality: ' + (meta.flightLivePunctuality || '-'));
  lines.push('Live Arrival Updated At: ' + (meta.flightLiveArrivalUpdatedAt || '-'));
  lines.push('Live Flight Status: ' + (meta.flightLiveStatus || '-'));
  lines.push('Live Flight Last Checked At: ' + (meta.flightLiveLastCheckedAt || '-'));
  lines.push('Live Flight No Data Reason: ' + (meta.flightLiveNoDataReason || '-'));
  lines.push('Live Flight Last Error: ' + (meta.flightLiveLastError || '-'));
  lines.push('Pickup Airport Location: ' + (meta.pickupAirportLocation || '-'));
  lines.push('Pickup: ' + (meta.pickup || '-'));
  lines.push('Extra Stops: ' + ((meta.extraStops && meta.extraStops.length) ? meta.extraStops.join(' -> ') : '-'));
  lines.push('Last Drop Off Destination: ' + (meta.dropoff || '-'));
  lines.push('Client or Referral: ' + (meta.clientName || '-'));
  lines.push('Cars: ' + normalizeCarCount_(meta.carCount));
  lines.push('Price: ' + (meta.price || '-') + ' ' + (meta.priceCurrency || ''));
  lines.push('Booking Source: ' + (meta.bookingSource || '-'));
  lines.push('Payment Status: ' + (meta.paymentStatus || '-'));
  lines.push('Color: ' + (meta.colorName || '-'));
  lines.push('Driver: ' + (meta.driver || '-'));
  lines.push('Car Plate: ' + (meta.carPlate || '-'));

  var history = Array.isArray(meta.auditHistory) ? meta.auditHistory : [];
  if (history.length) {
    lines.push('History:');
    history.forEach(function (h) {
      lines.push('- ' + h);
    });
  }

  lines.push('');
  lines.push('[[TPMETA]]' + JSON.stringify(meta));
  return lines.join('\n');
}

/**
 * Extract metadata JSON from description.
 */
function extractBookingMetaFromDescription_(desc) {
  if (!desc) return null;
  var marker = '[[TPMETA]]';
  var idx = desc.indexOf(marker);
  if (idx === -1) return null;
  var jsonStr = desc.substring(idx + marker.length).trim();
  if (!jsonStr) return null;
  try {
    return JSON.parse(jsonStr);
  } catch (e) {
    return null;
  }
}

function findCalendarEventById_(eventId, calendarKeyOptional) {
  if (!eventId) return null;
  var defs = calendarKeyOptional
    ? [{ key: calendarKeyOptional }]
    : [{ key: 'main' }, { key: 'website' }];

  for (var i = 0; i < defs.length; i++) {
    var key = defs[i].key === 'website' ? 'website' : 'main';
    var calId = key === 'website' ? WEBSITE_BOOKING_CALENDAR_ID : BOOKING_CALENDAR_ID;
    if (!calId) continue;
    var cal = CalendarApp.getCalendarById(calId);
    if (!cal) continue;
    var ev = cal.getEventById(eventId);
    if (ev) return { event: ev, calendarKey: key };
  }
  return null;
}

function parseMacauDateTime_(dateStr, timeStr) {
  if (!dateStr) return null;
  var safeTime = (timeStr && String(timeStr).trim()) ? String(timeStr).trim() : '00:00';
  var d = new Date(String(dateStr) + 'T' + safeTime + ':00' + MACAU_UTC_OFFSET);
  if (isNaN(d.getTime())) return null;
  return d;
}

function formatDateMacau_(dateObj, pattern) {
  if (!dateObj || isNaN(dateObj.getTime())) return '';
  return Utilities.formatDate(dateObj, MACAU_TZ, pattern || 'yyyy-MM-dd HH:mm');
}

function nowMacauDateTime_() {
  return formatDateMacau_(new Date(), 'yyyy-MM-dd HH:mm');
}

function isTrueBool_(value) {
  if (value === true || value === 1) return true;
  if (typeof value === 'string') {
    var t = value.trim().toLowerCase();
    return t === 'true' || t === '1' || t === 'yes' || t === 'y';
  }
  return false;
}

function isWithin24hWindow_(meta, nowDateOptional) {
  if (!meta || !isTrueBool_(meta.isAirportTransfer)) return false;
  if (!meta.flightNo || !String(meta.flightNo).trim()) return false;
  var bookingAt = parseMacauDateTime_(meta.date, meta.startTime || '00:00');
  if (!bookingAt) return false;

  var now = nowDateOptional || new Date();
  var windowStart = new Date(bookingAt.getTime() - 24 * 60 * 60 * 1000);
  return now.getTime() >= windowStart.getTime();
}

function maybeRefreshLiveFlightStatusAfterSave_(eventObj, meta) {
  if (!eventObj || !meta) return;
  var eventId = eventObj.getId ? eventObj.getId() : '';
  if (String(meta.flightLiveStatus || '').trim().toLowerCase() === 'arrived') return;
  if (eventId) {
    var postCheckpointId = 'after_arrival_' + FLIGHT_POST_ARRIVAL_MINUTES + 'm';
    var postMapKey = flightCheckpointKey_(eventId, postCheckpointId);
    var checkpointMap = getFlightCheckpointMap_();
    var etaStateMap = getFlightEtaStateMap_();
    if (checkpointMap[postMapKey] || (etaStateMap[eventId] && etaStateMap[eventId].arrivedDone)) {
      return;
    }
  }
  if (!isWithin24hWindow_(meta, new Date())) return;

  var statusResult = getLiveFlightStatusForMeta_(meta, true);
  // Even without data, persist last checked timestamp for visibility/debug.
  meta.flightLiveLastCheckedAt = nowMacauDateTime_();
  meta.flightLiveNoDataReason = '';
  meta.flightLiveLastError = '';
  if (statusResult && statusResult.ok && statusResult.hasData) {
    applyLiveFlightStatusToMeta_(meta, statusResult);
    if (isArrivalCheckpointReached_(statusResult, new Date()) || shouldForceArrivalByBookingTime_(meta, new Date())) {
      // If booking is created late and flight already reached ETA+5m, mark terminal state now.
      meta.flightLiveStatus = 'Arrived';
      meta.flightLiveArrivalUpdatedAt = nowMacauDateTime_();
      if (eventId) {
        var postCheckpointId = 'after_arrival_' + FLIGHT_POST_ARRIVAL_MINUTES + 'm';
        var checkpointMap = getFlightCheckpointMap_();
        checkpointMap[flightCheckpointKey_(eventId, postCheckpointId)] = Date.now();
        saveFlightCheckpointMap_(checkpointMap);

        var etaStateMap = getFlightEtaStateMap_();
        var etaState = etaStateMap[eventId] || {};
        etaState.arrivedDone = true;
        etaState.updatedAtMs = Date.now();
        etaStateMap[eventId] = etaState;
        saveFlightEtaStateMap_(etaStateMap);
      }
    } else {
      maybeSendImmediateFlightNotificationAfterSave_(eventObj, meta, statusResult);
    }
    meta.flightLiveNoDataReason = '';
    meta.flightLiveLastError = '';
  } else if (statusResult && statusResult.ok) {
    meta.flightLiveNoDataReason = String(statusResult.noDataReason || 'api_no_data');
  } else if (statusResult && !statusResult.ok) {
    meta.flightLiveNoDataReason = String(statusResult.noDataReason || 'api_error');
    meta.flightLiveLastError = String(statusResult.error || 'Flight API error');
  }
  eventObj.setDescription(buildDescriptionFromMeta_(meta));
}

function parseDateValueToIso_(value) {
  if (value == null || value === '') return '';
  if (value instanceof Date) {
    if (isNaN(value.getTime())) return '';
    return value.toISOString();
  }
  if (typeof value === 'number') {
    var ms = value < 1000000000000 ? value * 1000 : value;
    var dNum = new Date(ms);
    return isNaN(dNum.getTime()) ? '' : dNum.toISOString();
  }
  var text = String(value).trim();
  if (!text) return '';
  var parsed = new Date(text);
  if (isNaN(parsed.getTime())) return '';
  return parsed.toISOString();
}

function getByPath_(obj, path) {
  if (!obj || !path) return null;
  var parts = String(path).split('.');
  var cur = obj;
  for (var i = 0; i < parts.length; i++) {
    if (cur == null) return null;
    var key = parts[i];
    if (key === '[]') {
      if (!Array.isArray(cur) || !cur.length) return null;
      cur = cur[0];
      continue;
    }
    if (key === '0') {
      if (!Array.isArray(cur) || !cur.length) return null;
      cur = cur[0];
      continue;
    }
    cur = cur[key];
  }
  return cur;
}

function firstNonEmptyByPaths_(obj, paths) {
  for (var i = 0; i < paths.length; i++) {
    var v = getByPath_(obj, paths[i]);
    if (v == null) continue;
    if (typeof v === 'string' && !v.trim()) continue;
    return v;
  }
  return null;
}

function extractFlightPayload_(jsonObj) {
  var root = jsonObj;
  if (Array.isArray(jsonObj) && jsonObj.length) root = jsonObj[0];
  if (jsonObj && jsonObj.data && Array.isArray(jsonObj.data) && jsonObj.data.length) {
    root = jsonObj.data[0];
  }

  var statusRaw = firstNonEmptyByPaths_(root, [
    'status',
    'flight_status',
    'arrival.quality',
    'live.status',
    'arrival.status',
    'flight.status'
  ]);
  var arrivalRaw = firstNonEmptyByPaths_(root, [
    'liveArrivalTime',
    'realArrivalTime',
    'actualArrivalTime',
    'arrival.actual',
    'arrival.actualTime.utc',
    'arrival.actualTime.local',
    'arrival.runwayTime.utc',
    'arrival.runwayTime.local',
    'arrival.revisedTime.utc',
    'arrival.revisedTime.local',
    'arrival.actualTime',
    'arrival.actual_time',
    'live.arrival',
    'flight.arrival.actual',
    'times.actualArrival'
  ]);
  var updatedRaw = firstNonEmptyByPaths_(root, [
    'updatedAt',
    'lastUpdated',
    'last_updated',
    'live.updatedAt',
    'arrival.updatedAt',
    'times.updatedAt'
  ]);
  var scheduledRaw = firstNonEmptyByPaths_(root, [
    'arrival.scheduledTime.utc',
    'arrival.scheduledTime.local',
    'arrival.scheduled',
    'times.scheduledArrival',
    'scheduledArrivalTime'
  ]);

  var arrivalIso = parseDateValueToIso_(arrivalRaw);
  var updatedIso = parseDateValueToIso_(updatedRaw);
  var scheduledIso = parseDateValueToIso_(scheduledRaw);
  if (!updatedIso) updatedIso = new Date().toISOString();

  return {
    statusText: statusRaw == null ? '' : String(statusRaw),
    liveArrivalTimeIso: arrivalIso,
    updatedAtIso: updatedIso,
    scheduledArrivalTimeIso: scheduledIso
  };
}

function classifyFlightPunctuality_(liveArrivalIso, scheduledArrivalIso) {
  var live = parseDateValueToIso_(liveArrivalIso);
  var scheduled = parseDateValueToIso_(scheduledArrivalIso);
  if (!live || !scheduled) {
    return { label: '', delayMinutes: null };
  }

  var liveDate = new Date(live);
  var scheduledDate = new Date(scheduled);
  if (isNaN(liveDate.getTime()) || isNaN(scheduledDate.getTime())) {
    return { label: '', delayMinutes: null };
  }

  var diffMinutes = Math.round((liveDate.getTime() - scheduledDate.getTime()) / 60000);
  var absDiff = Math.abs(diffMinutes);
  if (absDiff <= 15) {
    return { label: 'ON TIME', delayMinutes: diffMinutes };
  }
  if (diffMinutes > 15) {
    return { label: 'DELAYED', delayMinutes: diffMinutes };
  }
  return { label: 'EARLY ARRIVAL', delayMinutes: diffMinutes };
}

function getFlightApiConfig_() {
  var props = PropertiesService.getScriptProperties();
  var urlTemplate = props.getProperty('FLIGHT_STATUS_API_URL') ||
    'https://aerodatabox.p.rapidapi.com/flights/number/{flightNo}?withAircraftImage=false&withLocation=false&withFlightPlan=false';
  var apiKey = props.getProperty('FLIGHT_STATUS_API_KEY') || '';
  var apiKeyHeader = props.getProperty('FLIGHT_STATUS_API_KEY_HEADER') || 'x-rapidapi-key';
  var authToken = props.getProperty('FLIGHT_STATUS_AUTH_BEARER') || '';
  var extraHeadersRaw = props.getProperty('FLIGHT_STATUS_EXTRA_HEADERS_JSON') || '';
  var extraHeaders = {};
  if (extraHeadersRaw) {
    try {
      var parsed = JSON.parse(extraHeadersRaw);
      if (parsed && typeof parsed === 'object') extraHeaders = parsed;
    } catch (e) {
      // Keep running with no extra headers if JSON is invalid.
      extraHeaders = {};
    }
  }

  return {
    urlTemplate: urlTemplate,
    apiKey: apiKey,
    apiKeyHeader: apiKeyHeader,
    authToken: authToken,
    extraHeaders: extraHeaders
  };
}

var FLIGHT_API_CACHE_PROP = 'flight_api_cache_v1';
var FLIGHT_API_RATE_LIMIT_UNTIL_PROP = 'flight_api_rate_limit_until';
var FLIGHT_API_CACHE_KEEP_MS = 2 * 24 * 60 * 60 * 1000;
var FLIGHT_API_CACHE_TTL_SUCCESS_MS = 20 * 60 * 1000;
var FLIGHT_API_CACHE_TTL_NODATA_MS = 8 * 60 * 1000;
var FLIGHT_API_CACHE_TTL_ERROR_MS = 3 * 60 * 1000;
var FLIGHT_API_RATE_LIMIT_COOLDOWN_MS = 20 * 60 * 1000;

function flightApiCacheKey_(flightNo, bookingDateLocal) {
  var n = String(flightNo || '').trim().toUpperCase().replace(/\s+/g, '');
  var d = String(bookingDateLocal || '').trim();
  return d ? (n + '|' + d) : n;
}

function getFlightApiCache_() {
  var props = PropertiesService.getScriptProperties();
  var raw = props.getProperty(FLIGHT_API_CACHE_PROP);
  if (!raw) return {};
  try {
    var parsed = JSON.parse(raw);
    var now = Date.now();
    var out = {};
    Object.keys(parsed || {}).forEach(function (k) {
      var item = parsed[k];
      if (!item || typeof item !== 'object') return;
      var ts = Number(item.ts || 0);
      if (!ts || now - ts > FLIGHT_API_CACHE_KEEP_MS) return;
      out[k] = item;
    });
    return out;
  } catch (e) {
    return {};
  }
}

function saveFlightApiCache_(cache) {
  var map = cache || {};
  var keys = Object.keys(map);
  if (keys.length > 300) {
    keys.sort(function (a, b) {
      return Number(map[b].ts || 0) - Number(map[a].ts || 0);
    });
    var trimmed = {};
    keys.slice(0, 300).forEach(function (k) { trimmed[k] = map[k]; });
    map = trimmed;
  }
  PropertiesService.getScriptProperties().setProperty(FLIGHT_API_CACHE_PROP, JSON.stringify(map));
}

function readFlightApiCacheResult_(key) {
  if (!key) return null;
  var cache = getFlightApiCache_();
  var item = cache[key];
  if (!item) return null;
  if (Date.now() > Number(item.expiresAt || 0)) return null;
  return item.result || null;
}

function writeFlightApiCacheResult_(key, result, ttlMs) {
  if (!key || !result) return;
  var cache = getFlightApiCache_();
  var now = Date.now();
  cache[key] = {
    ts: now,
    expiresAt: now + Math.max(1000, Number(ttlMs || FLIGHT_API_CACHE_TTL_ERROR_MS)),
    result: result
  };
  saveFlightApiCache_(cache);
}

function getFlightApiRateLimitUntilMs_() {
  var raw = PropertiesService.getScriptProperties().getProperty(FLIGHT_API_RATE_LIMIT_UNTIL_PROP);
  var v = Number(raw || 0);
  return isNaN(v) ? 0 : v;
}

function setFlightApiRateLimitUntilMs_(untilMs) {
  var props = PropertiesService.getScriptProperties();
  var safe = Math.max(0, Number(untilMs || 0));
  if (safe <= Date.now()) {
    props.deleteProperty(FLIGHT_API_RATE_LIMIT_UNTIL_PROP);
  } else {
    props.setProperty(FLIGHT_API_RATE_LIMIT_UNTIL_PROP, String(safe));
  }
}

function normalizeFlightNoCandidates_(flightNoRaw) {
  var raw = String(flightNoRaw || '').trim().toUpperCase();
  if (!raw) return [];

  var out = [];
  var seen = {};
  function add(v) {
    var t = String(v || '').trim();
    if (!t || seen[t]) return;
    seen[t] = true;
    out.push(t);
  }

  add(raw.replace(/\s+/g, ' '));
  add(raw.replace(/\s+/g, ''));

  var compact = raw.replace(/\s+/g, '');
  var m = compact.match(/^([A-Z]{2,3})(\d{1,4}[A-Z]?)$/);
  if (m) add(m[1] + ' ' + m[2]);

  return out;
}

function buildFlightStatusUrl_(urlTemplate, flightNo, bookingDateLocal) {
  var encoded = encodeURIComponent(String(flightNo || '').trim());
  var url = urlTemplate.indexOf('{flightNo}') >= 0
    ? urlTemplate.replace('{flightNo}', encoded)
    : (urlTemplate + (urlTemplate.indexOf('?') >= 0 ? '&' : '?') + 'flightNo=' + encoded);

  if (bookingDateLocal && /^\d{4}-\d{2}-\d{2}$/.test(String(bookingDateLocal))) {
    if (url.indexOf('{dateLocal}') >= 0) {
      url = url.replace('{dateLocal}', encodeURIComponent(String(bookingDateLocal)));
    } else if (
      url.indexOf('aerodatabox.p.rapidapi.com/flights/number/') >= 0 &&
      url.indexOf('/' + bookingDateLocal + '?') === -1 &&
      url.indexOf('/' + bookingDateLocal) === -1
    ) {
      var qIdx = url.indexOf('?');
      if (qIdx >= 0) {
        url = url.substring(0, qIdx) + '/' + bookingDateLocal + url.substring(qIdx);
      } else {
        url = url + '/' + bookingDateLocal;
      }
    }
  }

  return url;
}

function fetchFlightStatusFromApi_(flightNo, bookingDateLocal) {
  var candidates = normalizeFlightNoCandidates_(flightNo);
  if (!candidates.length) {
    return { ok: false, error: 'Missing flight number' };
  }

  var primaryKey = flightApiCacheKey_(candidates[0], bookingDateLocal || '');
  var cachedPrimary = readFlightApiCacheResult_(primaryKey);
  if (cachedPrimary) return cachedPrimary;

  var noDateKey = flightApiCacheKey_(candidates[0], '');
  var cachedNoDate = readFlightApiCacheResult_(noDateKey);
  var hasBookingDate = bookingDateLocal && /^\d{4}-\d{2}-\d{2}$/.test(String(bookingDateLocal));
  if (!hasBookingDate && cachedNoDate && cachedNoDate.ok && cachedNoDate.hasData) return cachedNoDate;

  var rateLimitedUntil = getFlightApiRateLimitUntilMs_();
  if (rateLimitedUntil > Date.now()) {
    if (cachedNoDate) return cachedNoDate;
    return {
      ok: true,
      hasData: false,
      noDataReason: 'rate_limited_cooldown'
    };
  }

  var cfg = getFlightApiConfig_();
  var urlTemplate = cfg.urlTemplate || '';
  var apiKey = cfg.apiKey || '';
  var apiKeyHeader = cfg.apiKeyHeader || 'x-api-key';
  var authToken = cfg.authToken || '';

  if (!apiKey) {
    return { ok: false, error: 'FLIGHT_STATUS_API_KEY not configured in Script Properties' };
  }

  if (!urlTemplate) {
    return { ok: false, error: 'FLIGHT_STATUS_API_URL not configured' };
  }

  var headers = {};
  Object.keys(cfg.extraHeaders || {}).forEach(function (k) {
    if (!k) return;
    headers[k] = String(cfg.extraHeaders[k]);
  });

  if (apiKey) headers[apiKeyHeader] = apiKey;
  if (authToken) headers.Authorization = 'Bearer ' + authToken;

  var lastError = '';
  var hadSuccessWithoutArrival = false;

  for (var i = 0; i < candidates.length; i++) {
    var candidate = candidates[i];
    var candidateKeyDate = flightApiCacheKey_(candidate, bookingDateLocal || '');
    var candidateKeyNoDate = flightApiCacheKey_(candidate, '');
    var candidateCachedDate = readFlightApiCacheResult_(candidateKeyDate);
    if (candidateCachedDate) return candidateCachedDate;
    var candidateCachedNoDate = !hasBookingDate ? readFlightApiCacheResult_(candidateKeyNoDate) : null;
    if (!hasBookingDate && candidateCachedNoDate && candidateCachedNoDate.ok && candidateCachedNoDate.hasData) {
      return candidateCachedNoDate;
    }

    var urls = [];
    if (hasBookingDate) {
      // Prefer date-local endpoint first so same-day bookings resolve the correct leg.
      urls.push(buildFlightStatusUrl_(urlTemplate, candidate, String(bookingDateLocal)));
    } else {
      urls.push(buildFlightStatusUrl_(urlTemplate, candidate, ''));
    }

    for (var u = 0; u < urls.length; u++) {
      var url = urls[u];

      if (url.indexOf('aerodatabox.p.rapidapi.com') >= 0 && !headers['x-rapidapi-host']) {
        headers['x-rapidapi-host'] = 'aerodatabox.p.rapidapi.com';
      }

      var resp = UrlFetchApp.fetch(url, {
        method: 'get',
        headers: headers,
        muteHttpExceptions: true
      });

      var code = resp.getResponseCode();
      var body = resp.getContentText() || '';
      if (code < 200 || code >= 300) {
        // Continue on 404 to try alternate formats; stop quickly on rate limit.
        if (code === 404) {
          lastError = 'Flight API HTTP 404';
          continue;
        }
        if (code === 429) {
          setFlightApiRateLimitUntilMs_(Date.now() + FLIGHT_API_RATE_LIMIT_COOLDOWN_MS);
          var rateRes = { ok: true, hasData: false, noDataReason: 'rate_limited_cooldown' };
          writeFlightApiCacheResult_(candidateKeyDate, rateRes, FLIGHT_API_CACHE_TTL_ERROR_MS);
          writeFlightApiCacheResult_(candidateKeyNoDate, rateRes, FLIGHT_API_CACHE_TTL_ERROR_MS);
          return rateRes;
        }
        lastError = 'Flight API HTTP ' + code + ': ' + body.substring(0, 250);
        continue;
      }

      var parsed;
      try {
        parsed = JSON.parse(body);
      } catch (e) {
        lastError = 'Flight API invalid JSON';
        continue;
      }

      var payload = extractFlightPayload_(parsed);
      if (!payload.liveArrivalTimeIso) {
        hadSuccessWithoutArrival = true;
        continue;
      }

      var okRes = {
        ok: true,
        hasData: true,
        statusText: payload.statusText || '',
        liveArrivalTimeIso: payload.liveArrivalTimeIso,
        liveArrivalTimeMacau: formatDateMacau_(new Date(payload.liveArrivalTimeIso), 'yyyy-MM-dd HH:mm'),
        scheduledArrivalTimeIso: payload.scheduledArrivalTimeIso || '',
        scheduledArrivalTimeMacau: payload.scheduledArrivalTimeIso
          ? formatDateMacau_(new Date(payload.scheduledArrivalTimeIso), 'yyyy-MM-dd HH:mm')
          : '',
        updatedAtIso: payload.updatedAtIso,
        updatedAtMacau: formatDateMacau_(new Date(payload.updatedAtIso), 'yyyy-MM-dd HH:mm')
      };
      var punctuality = classifyFlightPunctuality_(okRes.liveArrivalTimeIso, okRes.scheduledArrivalTimeIso);
      okRes.punctuality = punctuality.label;
      okRes.delayMinutes = punctuality.delayMinutes;
      writeFlightApiCacheResult_(candidateKeyDate, okRes, FLIGHT_API_CACHE_TTL_SUCCESS_MS);
      writeFlightApiCacheResult_(candidateKeyNoDate, okRes, FLIGHT_API_CACHE_TTL_SUCCESS_MS);
      writeFlightApiCacheResult_(primaryKey, okRes, FLIGHT_API_CACHE_TTL_SUCCESS_MS);
      writeFlightApiCacheResult_(noDateKey, okRes, FLIGHT_API_CACHE_TTL_SUCCESS_MS);
      return okRes;
    }
  }

  if (hadSuccessWithoutArrival) {
    var noDataRes = { ok: true, hasData: false, noDataReason: 'api_no_arrival_data' };
    writeFlightApiCacheResult_(primaryKey, noDataRes, FLIGHT_API_CACHE_TTL_NODATA_MS);
    writeFlightApiCacheResult_(noDateKey, noDataRes, FLIGHT_API_CACHE_TTL_NODATA_MS);
    return noDataRes;
  }

  var errRes = { ok: false, error: lastError || 'Flight API lookup failed' };
  writeFlightApiCacheResult_(primaryKey, errRes, FLIGHT_API_CACHE_TTL_ERROR_MS);
  return errRes;
}

function runSetupAeroDataBoxFlightApi() {
  var props = PropertiesService.getScriptProperties();
  if (!props.getProperty('FLIGHT_STATUS_API_URL')) {
    props.setProperty(
      'FLIGHT_STATUS_API_URL',
      'https://aerodatabox.p.rapidapi.com/flights/number/{flightNo}?withAircraftImage=false&withLocation=false&withFlightPlan=false'
    );
  }
  if (!props.getProperty('FLIGHT_STATUS_API_KEY_HEADER')) {
    props.setProperty('FLIGHT_STATUS_API_KEY_HEADER', 'x-rapidapi-key');
  }
  if (!props.getProperty('FLIGHT_STATUS_EXTRA_HEADERS_JSON')) {
    props.setProperty(
      'FLIGHT_STATUS_EXTRA_HEADERS_JSON',
      JSON.stringify({ 'x-rapidapi-host': 'aerodatabox.p.rapidapi.com' })
    );
  }

  return {
    ok: true,
    configured: true,
    hasApiKey: !!props.getProperty('FLIGHT_STATUS_API_KEY'),
    missing: props.getProperty('FLIGHT_STATUS_API_KEY') ? [] : ['FLIGHT_STATUS_API_KEY']
  };
}

function getLiveFlightStatusForMeta_(meta, force) {
  if (!meta || !isTrueBool_(meta.isAirportTransfer)) {
    return { ok: true, hasData: false, noDataReason: 'not_airport_transfer' };
  }

  var flightNo = String(meta.flightNo || '').trim();
  if (!flightNo) {
    return { ok: true, hasData: false, noDataReason: 'missing_flight_no' };
  }

  var bookingAt = parseMacauDateTime_(meta.date, meta.startTime || '00:00');
  if (!bookingAt) {
    return { ok: true, hasData: false, noDataReason: 'missing_booking_time' };
  }

  var now = new Date();
  var windowStart = new Date(bookingAt.getTime() - 24 * 60 * 60 * 1000);
  if (!force && now.getTime() < windowStart.getTime()) {
    return { ok: true, hasData: false, noDataReason: 'before_24h_window' };
  }

  var apiRes = fetchFlightStatusFromApi_(flightNo, meta.date || '');
  if (!apiRes.ok) {
    return { ok: false, hasData: false, noDataReason: 'api_error', error: apiRes.error || 'Flight API error' };
  }
  if (!apiRes.hasData) {
    return {
      ok: true,
      hasData: false,
      noDataReason: apiRes.noDataReason || 'api_no_data'
    };
  }

  return {
    ok: true,
    hasData: true,
    noDataReason: null,
    statusText: apiRes.statusText || '',
    liveArrivalTimeIso: apiRes.liveArrivalTimeIso,
    liveArrivalTimeMacau: apiRes.liveArrivalTimeMacau,
    scheduledArrivalTimeIso: apiRes.scheduledArrivalTimeIso || '',
    scheduledArrivalTimeMacau: apiRes.scheduledArrivalTimeMacau || '',
    punctuality: apiRes.punctuality || '',
    delayMinutes: apiRes.delayMinutes,
    updatedAtIso: apiRes.updatedAtIso,
    updatedAtMacau: apiRes.updatedAtMacau
  };
}

function applyLiveFlightStatusToMeta_(meta, statusResult) {
  if (!meta || !statusResult || !statusResult.hasData) return;
  // This is the exact moment our backend pulled and stored live API data.
  var pulledAtMacau = nowMacauDateTime_();
  var statusText = String(statusResult.statusText || '').trim();
  var isArrivedLike = statusText.toLowerCase().indexOf('arriv') >= 0;
  var arrivedConfirmedByTime = false;
  if (isArrivedLike && statusResult.liveArrivalTimeIso) {
    var liveArrivalAt = new Date(statusResult.liveArrivalTimeIso);
    if (!isNaN(liveArrivalAt.getTime())) {
      var confirmAt = new Date(liveArrivalAt.getTime() + FLIGHT_POST_ARRIVAL_MINUTES * 60 * 1000);
      arrivedConfirmedByTime = Date.now() >= confirmAt.getTime();
    }
  }
  meta.flightLiveArrivalTime = statusResult.liveArrivalTimeIso || '';
  meta.flightLiveScheduledArrivalTime = statusResult.scheduledArrivalTimeIso || '';
  meta.flightLiveArrivalUpdatedAt = pulledAtMacau;
  // Only show explicit "Arrived" after the +5m checkpoint confirms it.
  if (isArrivedLike) {
    meta.flightLiveStatus = arrivedConfirmedByTime ? 'Arrived' : '';
  } else {
    meta.flightLiveStatus = statusText;
  }
  // Keep previous punctuality if API response temporarily lacks scheduled-arrival context.
  meta.flightLivePunctuality = getPunctualityLabel_(statusResult, meta) || '';
  meta.flightLiveLastCheckedAt = pulledAtMacau;
  meta.flightLiveNoDataReason = '';
  meta.flightLiveLastError = '';
}

function getPunctualityLabel_(statusResult, metaOptional) {
  var fromStatus = statusResult && statusResult.punctuality
    ? String(statusResult.punctuality).toUpperCase().trim()
    : '';
  if (fromStatus) return fromStatus;

  var fromStatusText = statusResult && statusResult.statusText
    ? String(statusResult.statusText).toUpperCase().trim()
    : '';
  if (fromStatusText.indexOf('DELAY') >= 0) return 'DELAYED';
  if (fromStatusText.indexOf('EARLY') >= 0) return 'EARLY ARRIVAL';

  var delayMinutes = statusResult && statusResult.delayMinutes != null
    ? Number(statusResult.delayMinutes)
    : NaN;
  if (!isNaN(delayMinutes)) {
    if (delayMinutes > 15) return 'DELAYED';
    if (delayMinutes < -15) return 'EARLY ARRIVAL';
  }

  var fromMeta = metaOptional && metaOptional.flightLivePunctuality
    ? String(metaOptional.flightLivePunctuality).toUpperCase().trim()
    : '';
  return fromMeta;
}

function isEarlyOrDelayed_(statusResult, metaOptional) {
  var p = getPunctualityLabel_(statusResult, metaOptional);
  return p === 'DELAYED' || p === 'EARLY ARRIVAL';
}

function getFlightCheckpointMap_() {
  var props = PropertiesService.getScriptProperties();
  var raw = props.getProperty('flight_notified_checkpoints');
  if (!raw) return {};
  try {
    var parsed = JSON.parse(raw);
    var now = Date.now();
    var keep = {};
    Object.keys(parsed).forEach(function (k) {
      if (parsed[k] && now - parsed[k] < 21 * 24 * 60 * 60 * 1000) {
        keep[k] = parsed[k];
      }
    });
    if (Object.keys(keep).length !== Object.keys(parsed).length) {
      props.setProperty('flight_notified_checkpoints', JSON.stringify(keep));
    }
    return keep;
  } catch (e) {
    return {};
  }
}

function saveFlightCheckpointMap_(map) {
  PropertiesService.getScriptProperties().setProperty('flight_notified_checkpoints', JSON.stringify(map || {}));
}

function getFlightEtaStateMap_() {
  var props = PropertiesService.getScriptProperties();
  var raw = props.getProperty('flight_eta_state_map');
  if (!raw) return {};
  try {
    var parsed = JSON.parse(raw);
    var now = Date.now();
    var keep = {};
    Object.keys(parsed).forEach(function (eventId) {
      var item = parsed[eventId];
      if (!item || typeof item !== 'object') return;
      var updatedAtMs = Number(item.updatedAtMs || 0);
      if (updatedAtMs && now - updatedAtMs < 21 * 24 * 60 * 60 * 1000) {
        keep[eventId] = item;
      }
    });
    if (Object.keys(keep).length !== Object.keys(parsed).length) {
      props.setProperty('flight_eta_state_map', JSON.stringify(keep));
    }
    return keep;
  } catch (e) {
    return {};
  }
}

function saveFlightEtaStateMap_(map) {
  PropertiesService.getScriptProperties().setProperty('flight_eta_state_map', JSON.stringify(map || {}));
}

function flightCheckpointKey_(eventId, checkpointId) {
  return String(eventId || '') + '|' + String(checkpointId || '');
}

function isCheckpointDueNow_(targetDate, nowDate, toleranceMs) {
  if (!targetDate || !nowDate) return false;
  var diff = Math.abs(nowDate.getTime() - targetDate.getTime());
  return diff <= (toleranceMs || 7 * 60 * 1000);
}

function isArrivalCheckpointReached_(statusResult, nowDate) {
  if (!statusResult || !statusResult.ok || !statusResult.hasData || !statusResult.liveArrivalTimeIso) return false;
  var arrivalAt = new Date(statusResult.liveArrivalTimeIso);
  if (isNaN(arrivalAt.getTime())) return false;
  var postAt = new Date(arrivalAt.getTime() + FLIGHT_POST_ARRIVAL_MINUTES * 60 * 1000);
  return (nowDate || new Date()).getTime() >= postAt.getTime();
}

function shouldForceArrivalByBookingTime_(meta, nowDateOptional) {
  if (!meta) return false;
  var bookingAt = parseMacauDateTime_(meta.date, meta.startTime || '00:00');
  if (!bookingAt) return false;
  var now = nowDateOptional || new Date();
  var forceAt = new Date(bookingAt.getTime() + FLIGHT_FORCE_COMPLETE_AFTER_BOOKING_MINUTES * 60 * 1000);
  return now.getTime() >= forceAt.getTime();
}

function hasPendingRelevantPreCheckpoints_(checkpointMap, eventId, baseAt, nowDate, toleranceMs) {
  if (!baseAt || isNaN(baseAt.getTime())) return false;
  var now = nowDate || new Date();
  var tol = toleranceMs || 7 * 60 * 1000;
  for (var i = 0; i < FLIGHT_CHECKPOINT_MINUTES_BEFORE.length; i++) {
    var mins = FLIGHT_CHECKPOINT_MINUTES_BEFORE[i];
    var key = flightCheckpointKey_(eventId, 'before_' + mins + 'm');
    if (checkpointMap[key]) continue;
    var checkpointDate = new Date(baseAt.getTime() - mins * 60 * 1000);
    // Ignore checkpoints far in the past (e.g., booking created inside 24h window).
    if (now.getTime() <= checkpointDate.getTime() + tol) {
      return true;
    }
  }
  return false;
}

function maybeSendFlightShiftNotification_(tokens, eventId, calendarKey, meta, statusResult, etaStateMap, nowDate) {
  if (!statusResult || !statusResult.ok || !statusResult.hasData || !statusResult.liveArrivalTimeIso) return 0;
  var punctuality = getPunctualityLabel_(statusResult, meta);
  if (punctuality !== 'DELAYED' && punctuality !== 'EARLY ARRIVAL') return 0;

  var etaAt = new Date(statusResult.liveArrivalTimeIso);
  if (isNaN(etaAt.getTime())) return 0;

  var state = etaStateMap[eventId] || null;
  var shouldSend = false;
  if (!state || !state.lastNotifiedEtaMs) {
    shouldSend = true;
  } else {
    var deltaMin = Math.abs(etaAt.getTime() - Number(state.lastNotifiedEtaMs || 0)) / 60000;
    if (deltaMin >= 15) shouldSend = true;
    if (String(state.lastNotifiedPunctuality || '') !== punctuality) shouldSend = true;
  }

  if (!shouldSend) {
    etaStateMap[eventId] = {
      lastSeenEtaMs: etaAt.getTime(),
      lastSeenPunctuality: punctuality,
      lastNotifiedEtaMs: state && state.lastNotifiedEtaMs ? Number(state.lastNotifiedEtaMs) : null,
      lastNotifiedPunctuality: state && state.lastNotifiedPunctuality ? String(state.lastNotifiedPunctuality) : '',
      updatedAtMs: (nowDate || new Date()).getTime(),
      arrivedDone: !!(state && state.arrivedDone)
    };
    return 0;
  }

  var notifId = 'eta_shift_' + punctuality.toLowerCase().replace(/\s+/g, '_');
  var sendRes = sendFlightCheckpointNotification_(
    tokens,
    eventId,
    calendarKey,
    'ETA shift',
    meta,
    statusResult,
    notifId
  );

  if (sendRes && sendRes.ok) {
    etaStateMap[eventId] = {
      lastSeenEtaMs: etaAt.getTime(),
      lastSeenPunctuality: punctuality,
      lastNotifiedEtaMs: etaAt.getTime(),
      lastNotifiedPunctuality: punctuality,
      updatedAtMs: (nowDate || new Date()).getTime(),
      arrivedDone: false
    };
    return 1;
  }

  return 0;
}

function sendFlightCheckpointNotification_(tokens, eventId, calendarKey, checkpointLabel, meta, statusResult, checkpointId) {
  if (!tokens || !tokens.length) return { ok: false, error: 'no tokens' };

  var punctuality = getPunctualityLabel_(statusResult, meta);

  var route = [pickupDisplayForMeta_(meta), meta && meta.dropoff ? String(meta.dropoff) : '']
    .filter(function (x) { return !!x; })
    .join(' -> ');
  var titleParts = [];
  titleParts.push('Flight ' + String(meta && meta.flightNo ? meta.flightNo : '').trim());
  if (punctuality) {
    titleParts.push(punctuality);
  }
  titleParts.push('checkpoint ' + checkpointLabel);
  if (statusResult && statusResult.liveArrivalTimeMacau) {
    titleParts.push('arrival ' + statusResult.liveArrivalTimeMacau);
  }
  if (statusResult && statusResult.statusText) {
    titleParts.push(String(statusResult.statusText));
  }
  if (route) {
    titleParts.push(route);
  }

  var title = titleParts.join(' | ');
  var notificationId = String(eventId || '') + ':' + String(checkpointId || Date.now());

  return sendFcm_(tokens, {
    type: 'flight_status_checkpoint',
    id: notificationId,
    eventId: eventId,
    calendarId: calendarKey || 'main',
    punctuality: punctuality,
    title: title
  });
}

function maybeSendImmediateFlightNotificationAfterSave_(eventObj, meta, statusResult) {
  if (!eventObj || !meta || !statusResult || !statusResult.ok || !statusResult.hasData) return;
  if (!isEarlyOrDelayed_(statusResult, meta)) return;

  var eventId = eventObj.getId ? eventObj.getId() : '';
  if (!eventId) return;

  var checkpointId = 'after_save_live';
  var checkpointMap = getFlightCheckpointMap_();
  var mapKey = flightCheckpointKey_(eventId, checkpointId);
  if (checkpointMap[mapKey]) return;

  var calendarKey = String(meta.calendarId || 'main').toLowerCase() === 'website' ? 'website' : 'main';
  var tokens = getFlightNotificationTokens_(calendarKey);
  var sendRes = sendFlightCheckpointNotification_(
    tokens,
    eventId,
    calendarKey,
    'after save',
    meta,
    statusResult,
    checkpointId
  );
  if (sendRes && sendRes.ok) {
    checkpointMap[mapKey] = Date.now();
    saveFlightCheckpointMap_(checkpointMap);
  }
}

function getFlightNotificationTokens_(calendarKey) {
  var seen = {};
  var out = [];
  [calendarKey || 'main', 'main', 'website'].forEach(function (key) {
    getAllTokensForCalendar_(key).forEach(function (token) {
      if (!token || seen[token]) return;
      seen[token] = true;
      out.push(token);
    });
  });
  return out;
}

function pickupDisplayForMeta_(meta) {
  if (!meta) return '';
  if (isTrueBool_(meta.isAirportTransfer)) {
    return String(meta.pickupAirportLocation || meta.pickup || '');
  }
  return String(meta.pickup || '');
}

function runFlightStatusCheck_() {
  var now = new Date();
  var toleranceMs = 7 * 60 * 1000;
  var scanFrom = new Date(now.getTime() - 36 * 60 * 60 * 1000);
  var scanTo = new Date(now.getTime() + 36 * 60 * 60 * 1000);

  var checkpointMap = getFlightCheckpointMap_();
  var etaStateMap = getFlightEtaStateMap_();
  var sent = 0;
  var checked = 0;
  var errors = [];

  var defs = [
    { key: 'main', id: BOOKING_CALENDAR_ID },
    { key: 'website', id: WEBSITE_BOOKING_CALENDAR_ID }
  ];

  defs.forEach(function (def) {
    if (!def.id) return;
    var cal = CalendarApp.getCalendarById(def.id);
    if (!cal) return;

    var events = cal.getEvents(scanFrom, scanTo);
    events.forEach(function (ev) {
      checked++;
      var meta = extractBookingMetaFromDescription_(ev.getDescription()) || {};
      if (!isTrueBool_(meta.isAirportTransfer)) return;
      if (String(meta.status || '').toUpperCase() === 'CANCELLED') return;
      if (!meta.flightNo) return;

      var bookingAt = parseMacauDateTime_(meta.date, meta.startTime || '00:00');
      if (!bookingAt) return;

      var statusResult = null;
      var postCheckpointId = 'after_arrival_' + FLIGHT_POST_ARRIVAL_MINUTES + 'm';
      var postMapKey = flightCheckpointKey_(ev.getId(), postCheckpointId);
      var arrivalDone = !!checkpointMap[postMapKey] || !!(etaStateMap[ev.getId()] && etaStateMap[ev.getId()].arrivedDone);

      var checkpointBaseAt = resolveCheckpointBaseTime_(meta, null, bookingAt);
      var needsLiveData = !arrivalDone || hasPendingRelevantPreCheckpoints_(checkpointMap, ev.getId(), checkpointBaseAt, now, toleranceMs);

      if (arrivalDone && !hasPendingRelevantPreCheckpoints_(checkpointMap, ev.getId(), checkpointBaseAt, now, toleranceMs)) {
        return;
      }

      if (needsLiveData) {
        statusResult = getLiveFlightStatusForMeta_(meta, true);
        if (statusResult.ok && statusResult.hasData) {
          applyLiveFlightStatusToMeta_(meta, statusResult);
          ev.setDescription(buildDescriptionFromMeta_(meta));
        }
      }

      checkpointBaseAt = resolveCheckpointBaseTime_(meta, statusResult, bookingAt);
      var dueBefore = [];
      FLIGHT_CHECKPOINT_MINUTES_BEFORE.forEach(function (mins) {
        var checkpointDate = new Date(checkpointBaseAt.getTime() - mins * 60 * 1000);
        var checkpointId = 'before_' + mins + 'm';
        var key = flightCheckpointKey_(ev.getId(), checkpointId);
        if (!checkpointMap[key] && isCheckpointDueNow_(checkpointDate, now, toleranceMs)) {
          dueBefore.push({ id: checkpointId, label: (mins / 60) + 'h before' });
        }
      });

      if (dueBefore.length > 0) {
        if (!statusResult || !statusResult.ok || !statusResult.hasData) {
          errors.push('No live status for event ' + ev.getId() + ' at pre-checkpoint');
        } else if (!isEarlyOrDelayed_(statusResult, meta)) {
          // On-time updates do not trigger push notifications.
        } else {
          var tokens = getFlightNotificationTokens_(def.key);
          dueBefore.forEach(function (cp) {
            var sendRes = sendFlightCheckpointNotification_(tokens, ev.getId(), def.key, cp.label, meta, statusResult, cp.id);
            if (sendRes.ok) {
              checkpointMap[flightCheckpointKey_(ev.getId(), cp.id)] = Date.now();
              sent++;
            }
          });
          sent += maybeSendFlightShiftNotification_(tokens, ev.getId(), def.key, meta, statusResult, etaStateMap, now);
        }
      } else if (statusResult && statusResult.ok && statusResult.hasData) {
        var tokensForShift = getFlightNotificationTokens_(def.key);
        sent += maybeSendFlightShiftNotification_(tokensForShift, ev.getId(), def.key, meta, statusResult, etaStateMap, now);
      }

      if (!checkpointMap[postMapKey] && statusResult && statusResult.ok && statusResult.hasData) {
        if (isArrivalCheckpointReached_(statusResult, now) || shouldForceArrivalByBookingTime_(meta, now)) {
          // At +5m after latest live arrival, mark arrived and stop further polling for this booking.
          meta.flightLiveStatus = 'Arrived';
          meta.flightLiveArrivalUpdatedAt = nowMacauDateTime_();
          ev.setDescription(buildDescriptionFromMeta_(meta));
          checkpointMap[postMapKey] = Date.now();
          if (!etaStateMap[ev.getId()]) etaStateMap[ev.getId()] = {};
          etaStateMap[ev.getId()].arrivedDone = true;
          etaStateMap[ev.getId()].updatedAtMs = now.getTime();
        }
      }
    });
  });

  saveFlightCheckpointMap_(checkpointMap);
  saveFlightEtaStateMap_(etaStateMap);
  return { ok: true, checked: checked, sent: sent, errors: errors.slice(0, 20) };
}

function hasPendingPreCheckpoints_(checkpointMap, eventId) {
  for (var i = 0; i < FLIGHT_CHECKPOINT_MINUTES_BEFORE.length; i++) {
    var mins = FLIGHT_CHECKPOINT_MINUTES_BEFORE[i];
    var key = flightCheckpointKey_(eventId, 'before_' + mins + 'm');
    if (!checkpointMap[key]) return true;
  }
  return false;
}

function parseMacauDateTimeText_(value) {
  var text = String(value || '').trim();
  if (!text) return null;
  var m = text.match(/^(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2})(?::\d{2})?$/);
  if (m) {
    return parseMacauDateTime_(m[1], m[2]);
  }
  var d = new Date(text);
  return isNaN(d.getTime()) ? null : d;
}

function formatLiveArrivalMacau_(isoText) {
  var text = String(isoText || '').trim();
  if (!text) return null;
  var d = new Date(text);
  if (isNaN(d.getTime())) return null;
  return formatDateMacau_(d, 'yyyy-MM-dd HH:mm');
}

function resolveCheckpointBaseTime_(meta, statusResult, fallbackBookingAt) {
  if (statusResult && statusResult.ok && statusResult.hasData && statusResult.liveArrivalTimeIso) {
    var liveIsoDate = new Date(statusResult.liveArrivalTimeIso);
    if (!isNaN(liveIsoDate.getTime())) return liveIsoDate;
  }
  var metaLive = parseMacauDateTimeText_(meta && meta.flightLiveArrivalTime);
  if (metaLive) return metaLive;
  return fallbackBookingAt;
}

function runFlightStatusCheck() {
  return runFlightStatusCheck_();
}

function runEnsureFlightStatusTrigger() {
  var fn = 'runFlightStatusCheck';
  var triggers = ScriptApp.getProjectTriggers();
  var existing = triggers.filter(function (t) {
    return t.getHandlerFunction && t.getHandlerFunction() === fn;
  });
  if (existing.length === 0) {
    ScriptApp.newTrigger(fn).timeBased().everyMinutes(5).create();
  }
  return {
    ok: true,
    functionName: fn,
    existingCount: existing.length,
    created: existing.length === 0
  };
}

function runRemoveFlightStatusTriggers() {
  var fn = 'runFlightStatusCheck';
  var removed = 0;
  ScriptApp.getProjectTriggers().forEach(function (t) {
    if (t.getHandlerFunction && t.getHandlerFunction() === fn) {
      ScriptApp.deleteTrigger(t);
      removed++;
    }
  });
  return { ok: true, removed: removed };
}

function runClearFlightCheckpointCache() {
  PropertiesService.getScriptProperties().deleteProperty('flight_notified_checkpoints');
  return { ok: true };
}

function runTestFlightPushNotification() {
  var mainTokens = getAllTokensForCalendar_('main') || [];
  var websiteTokens = getAllTokensForCalendar_('website') || [];
  var seen = {};
  var tokens = [];

  mainTokens.concat(websiteTokens).forEach(function (t) {
    if (!t || seen[t]) return;
    seen[t] = true;
    tokens.push(t);
  });

  if (!tokens.length) {
    return {
      ok: false,
      error: 'No registered FCM tokens for main/website',
      mainTokens: mainTokens.length,
      websiteTokens: websiteTokens.length,
      totalUniqueTokens: 0
    };
  }

  var nowMacau = formatDateMacau_(new Date(), 'yyyy-MM-dd HH:mm:ss');
  var payload = {
    type: 'flight_status_checkpoint',
    punctuality: 'DELAYED',
    delayMinutes: '20',
    id: 'manual_test_' + Date.now(),
    eventId: 'manual_test_event',
    calendarId: 'main',
    title: 'TEST PUSH | FLIGHT DELAYED | ' + nowMacau,
    message: 'Manual push test from WebApi.gs'
  };

  var sendRes = sendFcm_(tokens, payload);
  return {
    ok: !!(sendRes && sendRes.ok),
    mainTokens: mainTokens.length,
    websiteTokens: websiteTokens.length,
    totalUniqueTokens: tokens.length,
    payload: payload,
    sendResult: sendRes
  };
}


/**
 * One-time auth test for Drive, writes to your My Drive root.
 */
function testReceiptUploadAuth_() {
  var root = DriveApp.getRootFolder();  // your My Drive root
  var blob = Utilities.newBlob(
    'Transpolink receipt test',
    'text/plain',
    'transpolink-auth-root.txt'
  );
  root.createFile(blob);
}

/************ BORDER CROSSINGS ************/

/**
 * Read border crossing logs from a dedicated sheet tab "BorderCrossings".
 * Sheet layout (header row):
 * A: Date (yyyy-MM-dd)
 * B: Time (HH:mm as text)
 * C: Direction
 * D: FromRegion
 * E: ToRegion
 * F: CarPlate
 * G: DeviceId
 * H: Notes (optional)
 */
function handleBorderLogs_(ss, body) {
  var sheet = ss.getSheetByName('BorderCrossings');
  if (!sheet) {
    return { ok: false, error: 'BorderCrossings sheet not found' };
  }

  var lastRow = sheet.getLastRow();
  var lastCol = sheet.getLastColumn();
  if (lastRow < 2) {
    // No data rows yet
    return { ok: true, logs: [] };
  }

  var limit = Number(body.limit || 50);
  if (!limit || limit <= 0) limit = 50;

  var dataRowCount = lastRow - 1; // exclude header
  var rowsToGet = Math.min(limit, dataRowCount);

  // Read the last N rows (latest at the bottom in the sheet)
  var startRow = lastRow - rowsToGet + 1;
  var range = sheet.getRange(startRow, 1, rowsToGet, lastCol);
  var values = range.getValues();

  var logs = values.map(function (r) {
    var dateVal = r[0]; // A
    var timeVal = r[1]; // B

    // Normalise date string "yyyy-MM-dd"
    var dateStr = '';
    if (dateVal instanceof Date) {
      dateStr = Utilities.formatDate(dateVal, Session.getScriptTimeZone(), 'yyyy-MM-dd');
    } else if (dateVal != null) {
      dateStr = String(dateVal);
    }

    // Time stays as text HH:mm as stored in sheet
    var timeStr = '';
    if (timeVal instanceof Date) {
      timeStr = Utilities.formatDate(timeVal, Session.getScriptTimeZone(), 'HH:mm');
    } else if (timeVal != null) {
      timeStr = String(timeVal);
    }

    var timestampStr = dateStr;
    if (timeStr) {
      timestampStr = dateStr + ' ' + timeStr;
    }

    return {
      timestamp: timestampStr,
      direction: r[2] || '',     // C
      fromRegion: r[3] || '',    // D
      toRegion: r[4] || '',      // E
      carPlate: r[5] || '',      // F
      deviceId: r[6] || '',      // G
      notes: r[7] || ''          // H
    };
  });

  // Latest rows were at the bottom of the sheet; reverse so newest is first in the array
  logs.reverse();

  return { ok: true, logs: logs };
}

/**
 * Append a single border crossing log into the BorderCrossings sheet.
 * Expected body fields:
 * - direction   (e.g. "HK->CN" or "CN->HK")
 * - fromRegion  (e.g. "Hong Kong")
 * - toRegion    (e.g. "China")
 * - carPlate
 * - deviceId
 * - notes       (optional)
 * - timestamp   (optional ISO or "yyyy-MM-dd HH:mm"; if omitted, server time is used)
 */
function handleBorderLog_(ss, body) {
  var sheet = ss.getSheetByName('BorderCrossings');
  if (!sheet) {
    return { ok: false, error: 'BorderCrossings sheet not found' };
  }

  var direction = body.direction || '';
  var fromRegion = body.fromRegion || '';
  var toRegion = body.toRegion || '';
  var carPlate = body.carPlate || '';
  var deviceId = body.deviceId || '';
  var notes = body.notes || '';

  if (!direction || !fromRegion || !toRegion || !carPlate) {
    return { ok: false, error: 'Missing required borderLog fields' };
  }

  // Determine timestamp (Date) and then split into date + time text
  var now = new Date();
  var tsDate = now;
  if (body.timestamp) {
    try {
      var parsed = new Date(body.timestamp);
      if (!isNaN(parsed.getTime())) {
        tsDate = parsed;
      }
    } catch (e) {
      // ignore parse error, keep now
    }
  }

  var dateOnly = Utilities.formatDate(tsDate, Session.getScriptTimeZone(), 'yyyy-MM-dd');
  var timeOnly = Utilities.formatDate(tsDate, Session.getScriptTimeZone(), 'HH:mm');

  // Append new row after last row
  var lastRow = sheet.getLastRow();
  var targetRow = lastRow + 1;
  sheet.getRange(targetRow, 1, 1, 8).setValues([[
    dateOnly,       // A: date only
    timeOnly,       // B: time text
    direction,      // C
    fromRegion,     // D
    toRegion,       // E
    carPlate,       // F
    deviceId,       // G
    notes           // H
  ]]);

  return { ok: true, row: targetRow };
}

// --- FCM token storage (Script Properties) ---
function registerToken_(deviceId, nickname, secret, calendarId, fcmToken) {
  const badToken = !fcmToken || fcmToken === API_SHARED_SECRET || String(fcmToken).length < 30;
  if (!deviceId || badToken) {
    return { ok: false, error: 'deviceId or fcmToken invalid' };
  }
  // secret already validated in doPost against API_SHARED_SECRET
  const props = PropertiesService.getScriptProperties();
  const key = 'token:' + deviceId + ':' + (calendarId || 'website');
  props.setProperty(key, JSON.stringify({
    token: fcmToken,
    deviceId: deviceId,
    nickname: nickname || '',
    calendarId: calendarId || 'website',
    ts: Date.now()
  }));
  return { ok: true };
}

function unregisterToken_(deviceId, calendarId) {
  const props = PropertiesService.getScriptProperties();
  const key = 'token:' + deviceId + ':' + (calendarId || 'website');
  props.deleteProperty(key);
  return { ok: true };
}

function getAllTokensForCalendar_(calendarId) {
  const props = PropertiesService.getScriptProperties();
  const all = props.getProperties();
  const target = calendarId || 'website';
  const tokens = [];
  Object.keys(all).forEach(k => {
    if (k.indexOf('token:') === 0) {
      const obj = JSON.parse(all[k] || '{}');
      if (obj.calendarId === target && obj.token) tokens.push(obj.token);
    }
  });
  return tokens;
}

function removeTokenByValue_(tokenValue) {
  if (!tokenValue) return 0;
  var props = PropertiesService.getScriptProperties();
  var all = props.getProperties();
  var removed = 0;
  Object.keys(all).forEach(function (k) {
    if (k.indexOf('token:') !== 0) return;
    try {
      var obj = JSON.parse(all[k] || '{}');
      if (obj && obj.token === tokenValue) {
        props.deleteProperty(k);
        removed++;
      }
    } catch (e) {
      // Ignore malformed token records during cleanup.
    }
  });
  return removed;
}

// --- FCM sender (HTTP v1 using service account JSON key) ---
function sendFcm_(tokens, data) {
  if (!tokens || !tokens.length) return { ok: false, error: 'no tokens' };

  var props = PropertiesService.getScriptProperties();
  var projectId = props.getProperty('FCM_PROJECT_ID');
  var saEmail   = props.getProperty('FCM_SA_EMAIL');
  var saKey     = props.getProperty('FCM_SA_PRIVATE_KEY');

  if (!projectId || !saEmail || !saKey) {
    Logger.log('FCM missing -> projectId=' + projectId + ' saEmail=' + saEmail + ' hasKey=' + (!!saKey));
    return { ok: false, error: 'missing FCM v1 properties' };
  }

  // Robust key sanitization
  saKey = cleanPrivateKey_(saKey);
  if (!saKey) {
    return { ok: false, error: 'Invalid private key format (sanitization failed)' };
  }

  const tokenResult = getAccessTokenFromSa_(saEmail, saKey);
  if (!tokenResult.ok) return tokenResult;
  const accessToken = tokenResult.accessToken;

  var url = 'https://fcm.googleapis.com/v1/projects/' + projectId + '/messages:send';
  var results = [];
  var successCount = 0;
  var prunedUnregisteredCount = 0;

  tokens.forEach(function (t) {
    var body = {
      message: {
        token: t,
        data: data || {}
      }
    };

    var res = UrlFetchApp.fetch(url, {
      method: 'post',
      contentType: 'application/json; charset=utf-8',
      headers: { Authorization: 'Bearer ' + accessToken },
      payload: JSON.stringify(body),
      muteHttpExceptions: true
    });

    var code = res.getResponseCode();
    var body = res.getContentText();
    if (code >= 200 && code < 300) successCount++;
    if (code === 404 && body && body.indexOf('UNREGISTERED') !== -1) {
      prunedUnregisteredCount += removeTokenByValue_(t);
    }
    results.push({ code: code, body: body });
  });

  return {
    ok: successCount > 0,
    successCount: successCount,
    failureCount: Math.max(0, results.length - successCount),
    prunedUnregisteredCount: prunedUnregisteredCount,
    results: results
  };
}

function base64UrlEncode_(str) {
  // Use standard base64 then make it URL-safe manually to avoid signature issues with Byte[]/number[]
  const b64 = Utilities.base64Encode(str, Utilities.Charset.UTF_8);
  return toBase64Url_(b64);
}

function toBase64Url_(b64) {
  var out = String(b64 || '');
  out = out.split('+').join('-').split('/').join('_');
  while (out.length > 0 && out.charAt(out.length - 1) === '=') {
    out = out.substring(0, out.length - 1);
  }
  return out;
}

function removeWhitespace_(s) {
  var input = String(s || '');
  var out = '';
  for (var i = 0; i < input.length; i++) {
    var ch = input.charAt(i);
    if (ch === ' ' || ch === '\t' || ch === '\n' || ch === '\r' || ch === '\f' || ch === '\v') continue;
    out += ch;
  }
  return out;
}

/**
 * Ensures the private key is in proper PEM format with newlines.
 */
function cleanPrivateKey_(key) {
  if (!key) return null;

  // 1. Remove wrapping quotes if present (e.g. from JSON stringify)
  if (key.charAt(0) === '"' && key.charAt(key.length - 1) === '"') {
    key = key.substring(1, key.length - 1);
  }

  // 2. Handle literal "\n" (escaped newline) -> actual newline
  key = key.split('\\n').join('\n');

  // 3. Locate headers
  const header = '-----BEGIN PRIVATE KEY-----';
  const footer = '-----END PRIVATE KEY-----';
  const headerIdx = key.indexOf(header);
  const footerIdx = key.indexOf(footer);

  if (headerIdx === -1 || footerIdx === -1) {
    return null; // missing headers
  }

  // 4. Extract body (between header and footer)
  let body = key.substring(headerIdx + header.length, footerIdx);

  // 5. Remove all whitespace from body (spaces, newlines, tabs)
  body = removeWhitespace_(body);

  // 6. Reconstruct proper PEM: Header + newline + body + newline + Footer
  //    (Apps Script is generally fine with body explicitly on one line or chunks,
  //     but cleaning whitespace ensures no hidden carriage returns breakage)
  return header + '\n' + body + '\n' + footer;
}

function getAccessTokenFromSa_(saEmail, saKey) {
  const now = Math.floor(Date.now() / 1000);
  const header = { alg: 'RS256', typ: 'JWT' };
  const claimSet = {
    iss: saEmail,
    sub: saEmail,
    aud: 'https://oauth2.googleapis.com/token',
    iat: now,
    exp: now + 3600,
    scope: 'https://www.googleapis.com/auth/firebase.messaging'
  };

  const signingInput =
    base64UrlEncode_(JSON.stringify(header)) + '.' +
    base64UrlEncode_(JSON.stringify(claimSet));

  let signature;
  try {
    signature = Utilities.computeRsaSha256Signature(signingInput, saKey);
  } catch (e) {
    return { ok: false, error: 'computeRsaSha256Signature failed: ' + (e.message || e) };
  }

  const signatureB64 = Utilities.base64Encode(signature);
  const signatureUrlSafe = toBase64Url_(signatureB64);
  const jwt = signingInput + '.' + signatureUrlSafe;

  const tokenResp = UrlFetchApp.fetch('https://oauth2.googleapis.com/token', {
    method: 'post',
    payload: {
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: jwt
    },
    muteHttpExceptions: true
  });

  const tokenCode = tokenResp.getResponseCode();
  if (tokenCode !== 200) {
    return {
      ok: false,
      error: 'token exchange failed',
      code: tokenCode,
      body: tokenResp.getContentText()
    };
  }

  let tokenJson;
  try {
    tokenJson = JSON.parse(tokenResp.getContentText());
  } catch (e) {
    return { ok: false, error: 'invalid token JSON: ' + (e.message || e) };
  }

  if (!tokenJson.access_token) {
    return { ok: false, error: 'no access token in response' };
  }

  return { ok: true, accessToken: tokenJson.access_token };
}

// --- Website calendar watch scaffold (optional) ---
// Set WEBSITE_CALENDAR_ID and webhook URL before using these helpers.
// (WEBSITE_CALENDAR_ID already defined at top)

function startWebsiteWatch_() {
  const channelId = 'website-watch-' + Date.now();
  const res = Calendar.Events.watch({
    id: channelId,
    type: 'web_hook',
    address: 'https://script.google.com/macros/s/AKfycbxiUNIvQ0BehcT6viU1E26mcRWu8JzZTBouIf8hDRlFIxiqx6BDcPGt8urTlI0PMDJq/exec' // Your deployed Web App URL
  }, WEBSITE_CALENDAR_ID);
  PropertiesService.getScriptProperties().setProperties({
    website_channel_id: res.id,
    website_resource_id: res.resourceId,
    website_sync_token: ''
  }, false);
  return res;
}

// Prime sync token once after starting watch
function primeWebsiteSyncToken_() {
  const resp = Calendar.Events.list(WEBSITE_CALENDAR_ID, { singleEvents: true, maxResults: 1 });
  if (resp.nextSyncToken) {
    PropertiesService.getScriptProperties().setProperty('website_sync_token', resp.nextSyncToken);
  }
  return { ok: true, syncToken: resp.nextSyncToken };
}

// Call this from doPost when Google push headers are present
function handleWebsiteCalendarPush_() {
  const props = PropertiesService.getScriptProperties();
  const sync = props.getProperty('website_sync_token');
  const opt = { singleEvents: true, maxResults: 50 };
  if (sync) opt.syncToken = sync;

  let resp;
  try {
    resp = Calendar.Events.list(WEBSITE_CALENDAR_ID, opt);
  } catch (e) {
    if (String(e).indexOf('410') !== -1 || String(e).indexOf('Sync token is no longer valid') !== -1) {
       props.deleteProperty('website_sync_token');
       return { ok: false, error: 'Sync token expired. Resetting.' };
    }
    throw e;
  }

  const items = resp.items || [];
  if (resp.nextSyncToken) props.setProperty('website_sync_token', resp.nextSyncToken);

  const newEvents = items.filter(ev => ev.status === 'confirmed');
  if (!newEvents.length) return { ok: true, message: 'no new events' };

  // Deduplicate: skip events already notified
  const already = getNotifiedEvents_();
  const fresh = newEvents.filter(ev => !already[ev.id]);
  if (!fresh.length) return { ok: true, message: 'no unsent events' };

  // Website booking pushes are intentionally disabled.
  // Only delayed/early flight checkpoint notifications should be sent.
  fresh.forEach(ev => {
    markNotifiedEvent_(ev.id);
  });
  return { ok: true, sent: 0, skipped: fresh.length, reason: 'website_booking_notifications_disabled' };
}

// Time-based polling helper (use a time-driven trigger every minute)
function runPollWebsiteBookings() {
  var website = handleWebsiteCalendarPush_();
  var flights = runFlightStatusCheck_();
  return { ok: true, website: website, flights: flights };
}

// --- Notified events tracking (avoid duplicate pushes) ---
function getNotifiedEvents_() {
  const props = PropertiesService.getScriptProperties();
  const raw = props.getProperty('notified_events');
  if (!raw) return {};
  try {
    const parsed = JSON.parse(raw);
    const now = Date.now();
    // prune entries older than 14 days
    const keep = {};
    Object.keys(parsed).forEach(k => {
      if (parsed[k] && now - parsed[k] < 14 * 24 * 60 * 60 * 1000) {
        keep[k] = parsed[k];
      }
    });
    if (Object.keys(keep).length !== Object.keys(parsed).length) {
      props.setProperty('notified_events', JSON.stringify(keep));
    }
    return keep;
  } catch (e) {
    return {};
  }
}

function markNotifiedEvent_(eventId) {
  if (!eventId) return;
  const props = PropertiesService.getScriptProperties();
  const map = getNotifiedEvents_();
  map[eventId] = Date.now();
  props.setProperty('notified_events', JSON.stringify(map));
}

// Helper to clear cache manually if needed
function runClearNotifiedEvents() {
  PropertiesService.getScriptProperties().deleteProperty('notified_events');
  return { ok: true };
}



