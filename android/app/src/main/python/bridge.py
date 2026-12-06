"""Glue between the Vanish app (Kotlin) and the f*ck_data_brokers tool, which ships inside the app unchanged
as the package `fdbtool`. Every function takes the app's data folder, the mail app password and an optional
mail server, and returns JSON: {"ok": ...} or {"error": "..."}. The password only lives in the environment
for the length of one call."""

import json
import os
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
        os.environ['FDB_SMTP_PASS'] = password
    if smtp_host:
        os.environ['FDB_SMTP_HOST'] = smtp_host
        os.environ['FDB_IMAP_HOST'] = smtp_host.replace('smtp', 'imap', 1)
    else:
        os.environ.pop('FDB_IMAP_HOST', None)
    _certs()
    try:
        return json.dumps({'ok': work()}, default=str, ensure_ascii=False)
    except fdb.Oops as problem:
        return json.dumps({'error': str(problem)})
    except Exception as problem:
        return json.dumps({'error': type(problem).__name__ + ': ' + str(problem)[:300], 'trace': traceback.format_exc()[-2000:]})
    finally:
        os.environ.pop('FDB_SMTP_PASS', None)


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
