"""Glue between the Vanish app (Kotlin) and the f*ck_data_brokers tool, which ships inside the app unchanged
as the package `fdbtool`. Every function takes the app's data folder, the mail app password and an optional
mail server, and returns JSON: {"ok": ...} or {"error": "..."}. The password only lives in the environment
for the length of one call."""

import json
import os
import re
import ssl
import traceback

from fdbtool import fuck_data_brokers as fdb


def _certs():
    # Use Android's own trusted certificates if Python has no CA file of its own.
    paths = ssl.get_default_verify_paths()
    if paths.cafile or os.environ.get('SSL_CERT_FILE') or os.environ.get('SSL_CERT_DIR'):
        return
    for folder in ('/apex/com.android.conscrypt/cacerts', '/system/etc/security/cacerts'):
        if os.path.isdir(folder):
            os.environ['SSL_CERT_DIR'] = folder
            return


def _run(home, password, smtp_host, work):
    os.environ['FDB_HOME'] = home
    os.environ.pop('FDB_SMTP_PASS', None)
    os.environ.pop('FDB_SMTP_HOST', None)
    if password:
        password = password.strip()
        if re.fullmatch(r'[A-Za-z]{4}( [A-Za-z]{4}){3}', password):  # an app password as Google and Apple show it
            password = password.replace(' ', '')
        os.environ['FDB_SMTP_PASS'] = password
    if smtp_host:
        os.environ['FDB_SMTP_HOST'] = smtp_host
        os.environ['FDB_IMAP_HOST'] = smtp_host.replace('smtp', 'imap', 1)
    else:
        os.environ.pop('FDB_IMAP_HOST', None)
    _certs()
    os.environ.pop('FDB_SMTP_USER', None)
    try:
        profile = fdb.load().get('profile') or {}
        if login_for(profile.get('email')) != profile.get('email'):
            os.environ['FDB_SMTP_USER'] = login_for(profile['email'])  # the tool's own mail reading uses this too
    except Exception:
        pass
    try:
        return json.dumps({'ok': work()}, default=str, ensure_ascii=False)
    except fdb.Oops as problem:
        return json.dumps({'error': str(problem)})
    except Exception as problem:
        return json.dumps({'error': type(problem).__name__ + ': ' + str(problem)[:300], 'trace': traceback.format_exc()[-2000:]})
    finally:
        os.environ.pop('FDB_SMTP_PASS', None)


# ---------------------------------------------------------------- sending mail
# The tool sends over port 587 with STARTTLS. Some networks cut that connection off without a word, which shows
# up as "Connection unexpectedly closed". Gmail, Outlook, Yahoo and iCloud also take mail over port 465 with TLS
# from the first byte, so when 587 is cut off we try that before giving up, and say which step failed.

import smtplib
import socket
import time

PROVIDER_PASSWORD_HELP = {
    'smtp.gmail.com': 'Gmail wants an app password (16 letters from myaccount.google.com/apppasswords, with 2-Step Verification on), not your normal password.',
    'smtp-mail.outlook.com': 'Outlook wants an app password from account.microsoft.com/security, with two-step verification on.',
    'smtp.mail.yahoo.com': 'Yahoo wants an app password from Account security > Generate app password.',
    'smtp.mail.me.com': 'iCloud wants an app-specific password from account.apple.com > Sign-In and Security.',
}


def login_for(address):
    """The name to sign in with. Gmail, Outlook, Yahoo and iCloud deliver you+anything@ to you, but only take
    the plain address as a sign-in name; Gmail hangs up on the "+" form instead of saying so."""
    address = str(address or '').strip()
    local, _, domain = address.rpartition('@')
    if domain.lower() in fdb.FREE_MAIL and '+' in local:
        return local.split('+', 1)[0] + '@' + domain
    return address


def _login_name(profile):
    return os.environ.get('FDB_SMTP_USER') or login_for(profile['email'])


def _clean_password(host, password):
    # Google and Apple show app passwords in groups of four; the spaces are not part of them.
    if host in ('smtp.gmail.com', 'smtp.mail.me.com'):
        return password.replace(' ', '')
    return password


def _open_smtp(profile, password, log=None):
    """A logged-in connection to the person's own mail server, trying 587 then 465."""
    host = fdb.smtp_host(profile)
    if not host:
        raise fdb.Oops(fdb.SMTP_HELP)
    password = _clean_password(host, password or os.environ.get('FDB_SMTP_PASS') or '')
    if not password:
        raise fdb.Oops('No email app password is saved. Add one in Settings.')
    note = log.append if log is not None else (lambda line: None)
    tries = [('587 with STARTTLS', lambda: _starttls(host)), ('465 with TLS', lambda: smtplib.SMTP_SSL(host, 465, local_hostname='localhost', timeout=60, context=ssl.create_default_context()))]
    cut_off, at_sign_in = [], []
    for label, connect in tries:
        try:
            server = connect()
            note('Connected to ' + host + ' on port ' + label + '.')
        except (smtplib.SMTPServerDisconnected, ConnectionError, socket.timeout, TimeoutError, OSError) as problem:
            if isinstance(problem, socket.gaierror):
                raise fdb.Oops('Could not find the mail server ' + host + '. Check your internet connection, and the mail server in Settings if you set one.')
            note('Port ' + label + ': ' + (type(problem).__name__ + ' ' + str(problem)).strip()[:160])
            cut_off.append(label)
            continue
        try:
            server.login(_login_name(profile), password)
            note('Signed in as ' + _login_name(profile) + '.')
            return server
        except smtplib.SMTPAuthenticationError as problem:
            server.close()
            raise fdb.Oops('Your mail server turned the password down (' + str(problem.smtp_error[:120], 'utf-8', 'replace') + '). ' + PROVIDER_PASSWORD_HELP.get(host, 'It wants an app password, not your normal one.') + ' Also check the email address in Settings: ' + _login_name(profile) + '.')
        except smtplib.SMTPServerDisconnected as problem:
            server.close()
            note('Port ' + label + ': hung up during sign-in.')
            at_sign_in.append(label)
    if at_sign_in:
        raise fdb.Oops('Your mail server let Vanish connect, then hung up when it signed in. Gmail does that when the password is wrong. '
                       + PROVIDER_PASSWORD_HELP.get(host, 'It wants an app password, not your normal one.')
                       + ' Make a new one while signed in as ' + _login_name(profile) + ', paste it in Settings and save.')
    raise fdb.Oops('Your mail server hung up before Vanish could sign in (tried ' + ' and '.join(cut_off) + '). '
                   'This usually means the network is blocking outgoing mail: try again on Wi-Fi, or on mobile data if you were on Wi-Fi. '
                   'Also check the email address in Settings (' + _login_name(profile) + ') and that the mail server field is empty unless your provider needs it.')


def _starttls(host):
    server = smtplib.SMTP(host, 587, local_hostname='localhost', timeout=60)
    server.starttls(context=ssl.create_default_context())
    return server


def _smtp_send(profile, items, password=None, sent=lambda item: None):
    """Same job as the tool's smtp_send, with the fallback above."""
    server = _open_smtp(profile, password)
    try:
        for number, item in enumerate(items):
            if number:
                time.sleep(2)
            server.send_message(fdb.make_email(profile, item['to'], item['subject'], item['body']))
            sent(item)
    finally:
        try:
            server.quit()
        except Exception:
            server.close()


fdb.smtp_send = _smtp_send


def mail_test(home, password, smtp_host):
    """Settings > Test email: sign in to send and to read, step by step, sending nothing."""
    def work():
        state = fdb.load()
        profile = fdb.need_profile(state)
        log = []
        ok = True
        try:
            _open_smtp(profile, password, log).quit()
            log.append('Sending works.')
        except fdb.Oops as problem:
            ok = False
            log.append('Sending: ' + str(problem))
        try:
            host = fdb.imap_host(profile)
            import imaplib
            with imaplib.IMAP4_SSL(host, ssl_context=ssl.create_default_context(), timeout=60) as box:
                box.login(_login_name(profile), _clean_password(fdb.smtp_host(profile), password or ''))
                log.append('Reading replies works (' + host + ').')
        except Exception as problem:
            ok = False
            text = str(problem)
            if 'AUTHENTICATIONFAILED' in text or 'Invalid credentials' in text:
                log.append('Reading replies: your mailbox turned the password down. ' + PROVIDER_PASSWORD_HELP.get(fdb.smtp_host(profile), 'It wants an app password, not your normal one.'))
            else:
                log.append('Reading replies: ' + (type(problem).__name__ + ' ' + text).strip()[:200])
        return {'ok': ok, 'steps': log}
    return _run(home, password, smtp_host, work)


def tool(home, password, smtp_host, name, args_json):
    """Any of the tool's own commands (fdb_setup, fdb_mark_sent, fdb_read_reply, ...)."""
    return _run(home, password, smtp_host, lambda: fdb.call_tool(name, json.loads(args_json or '{}')))


def auto(home, password, smtp_host, limit, send, read):
    """The weekly routine: refresh the list, write, read replies, chase, send."""
    def work():
        state = fdb.load()
        done = fdb.routine(state, int(limit), bool(send), bool(read))
        fdb.save(state)
        return done
    return _run(home, password, smtp_host, work)


def _companies(state):
    found = fdb.read_more()
    place = (state.get('profile') or {}).get('place', '')
    by_broker = {}
    for request in state['requests'].values():
        by_broker[request['broker']] = request
    out = []
    for key, b in sorted(found.items(), key=lambda item: item[1]['name'].lower()):
        if not key.startswith('app-') or (place and place not in b.get('only', fdb.PLACES)):
            continue
        request = by_broker.get(key)
        out.append({'key': key, 'name': b['name'], 'email': b.get('email', ''), 'privacy_page': fdb.form_url(b),
                    'export_url': b.get('export_url', ''), 'delete_url': b.get('delete_url', ''),
                    'ref': request['ref'] if request else '', 'state': request['state'] if request else ''})
    return out


def companies(home):
    """Big companies and platforms, with their pages and whether a letter already went to them."""
    return _run(home, '', '', lambda: _companies(fdb.load()))


def company_letter(home, key, everything):
    """Write the deletion letter for one company. It goes out with the next run."""
    def work():
        state = fdb.load()
        fdb.need_profile(state)
        found = fdb.read_more()
        if key not in found:
            raise fdb.Oops('That company is not on the list.')
        if not found[key].get('email'):
            raise fdb.Oops(found[key]['name'] + ' publishes no privacy email address. Use their privacy page instead.')
        fdb.take(state, {key: found[key]})
        only_this = dict(state)
        only_this['brokers'] = {key: state['brokers'][key]}  # requests stay the same dict, so the letter lands in state
        made = fdb.prepare(only_this, 1, found[key]['name'], everything=bool(everything))
        if not made:
            raise fdb.Oops('A letter to ' + found[key]['name'] + ' already exists.')
        fdb.save(state)
        return {'ref': made[0]['ref'], 'subject': made[0]['subject']}
    return _run(home, '', '', work)


def places():
    return json.dumps({'ok': [[key, label] for key, (label, _law) in fdb.PLACES.items()]})
