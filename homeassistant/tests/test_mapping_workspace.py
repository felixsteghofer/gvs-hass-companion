import copy
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

import pytest
from homeassistant.exceptions import Unauthorized

from custom_components.dahoam.mapping_workspace import WorkspaceError, apply_draft, prepare, revision, view, workspace_get, workspace_submit
from custom_components.dahoam.model import review
from test_model import channels, config


def fixture():
    exact = review('light.test', config(), channels())[0]
    partial = dict(exact, uid='1.2', entity_id='light.partial', fingerprint='partial', status='partial', conflicts=['switch_state'], matching=['switch'], addresses={'switch': {'ha':[1],'knx':[1]}, 'switch_state': {'ha':[3],'knx':[2]}}, warnings=['S7 has additional unresolved functions'])
    saved = dict(exact, uid='1.3', entity_id='light.saved', fingerprint='saved')
    outside = dict(exact, uid='1.4', entity_id='light.outside', fingerprint='outside', in_sync=False)
    candidates = [exact, partial, saved, outside]
    inventory = {uid: {'title': name, 'ofun': '2'} for uid, name in [('1.1','Kitchen'),('1.2','Partial <img src=x>'),('1.3','Saved lamp'),('1.4','Outside sync'),('1.5','Blind')]}
    objects = [dict(uid=uid, name=obj['title'], function='14' if uid=='1.5' else '2', ets_channel=True, roles=['switch'], unknown=['Movement'] if uid=='1.5' else []) for uid,obj in inventory.items()]
    options = {'sync_targets': {'area_id': ['room']}, 'approved': {'light.saved': {'uid': '1.3', 'fingerprint': 'saved'}}, 'user_id': 'owner', 'knx_device': '1.1.10'}
    entry = SimpleNamespace(entry_id='p', title='Test panel', options=copy.deepcopy(options))
    entities = {c['entity_id']: {'entity_id': c['entity_id'], 'name': c['entity_id'].replace('light.','').title(), 'area_name': 'Kitchen'} for c in candidates}
    def update(entry, *, options): entry.options = options
    hass = SimpleNamespace(config_entries=SimpleNamespace(async_update_entry=Mock(side_effect=update)), states=SimpleNamespace(get=lambda eid: None), data={})
    panel = SimpleNamespace(entry=entry, inventory=inventory, registry=lambda: (entities, {}, {}), snapshot=lambda user: {'entities': list(entities.values())})
    hass.data['dahoam'] = {'p': panel}
    report = {'status': 'ready', 'candidates': candidates, 'knx_objects': objects, 'device_detection': {'status': 'automatic', 'address': '1.1.10'}}
    def context():
        current = copy.deepcopy(dict(entry.options))
        return {'panel': panel, 'options': current, 'inventory': copy.deepcopy(inventory), 'revision': revision(current, inventory), 'report': copy.deepcopy(report), 'snapshot': {'entities': list(entities.values())}}
    proposal = {'entity_id': exact['entity_id'], 'uid': exact['uid'], 'fingerprint': exact['fingerprint']}
    return hass, panel, context, proposal


def test_single_view_contains_all_objects_evidence_issues_and_current_approvals():
    hass, panel, context, proposal = fixture()
    result = view(context())
    assert len(result['objects']) == 5
    by_uid = {obj['uid']: obj for obj in result['objects']}
    assert by_uid['1.1']['status'] == 'ready' and by_uid['1.1']['candidates'][0]['can_approve']
    assert by_uid['1.1']['candidates'][0]['addresses'][0]['ha']
    assert by_uid['1.2']['candidates'][0]['issues'] and not by_uid['1.2']['candidates'][0]['can_approve']
    assert by_uid['1.3']['saved'][0]['valid']
    assert by_uid['1.4']['candidates'][0]['in_sync'] is False
    assert by_uid['1.5']['issues']
    hass.config_entries.async_update_entry.assert_not_called()


def test_submit_commits_atomically_and_returns_updated_counts_without_another_save_step():
    hass, panel, context, proposal = fixture()
    before = copy.deepcopy(panel.entry.options)
    result = apply_draft(hass, context(), [proposal], [])
    assert result['counts']['approved'] == 2
    assert result['revision'] != revision(before,panel.inventory)
    assert panel.entry.options['approved']['light.test']['uid'] == '1.1'
    for key in ('sync_targets','user_id','knx_device'): assert panel.entry.options[key] == before[key]
    assert hass.config_entries.async_update_entry.call_count == 1


def test_bad_fingerprint_partial_outside_sync_duplicate_and_stale_drafts_never_write():
    for proposals in ([{'entity_id':'light.test','uid':'1.1','fingerprint':'changed'}],
                      [{'entity_id':'light.partial','uid':'1.2','fingerprint':'partial'}],
                      [{'entity_id':'light.test','uid':'1.1','fingerprint':'a','extra':'bad'}]):
        hass, panel, context, proposal = fixture()
        with pytest.raises(WorkspaceError): apply_draft(hass,context(),proposals,[])
        hass.config_entries.async_update_entry.assert_not_called()
    hass,panel,context,proposal=fixture()
    with pytest.raises(WorkspaceError): apply_draft(hass,context(),[proposal,proposal],[])
    with pytest.raises(WorkspaceError): apply_draft(hass,context(),[proposal,dict(proposal,fingerprint='bad')],[])
    stale=context();panel.entry.options['user_id']='another-editor'
    with pytest.raises(WorkspaceError): apply_draft(hass,stale,[proposal],[])
    hass.config_entries.async_update_entry.assert_not_called()


def test_removal_is_previewed_then_saved_in_the_same_submission():
    hass,panel,context,proposal=fixture()
    preview=view(context(),['light.saved'])
    assert next(o for o in preview['objects'] if o['uid']=='1.3')['saved'][0]['removing']
    assert 'light.saved' in panel.entry.options['approved']
    result=apply_draft(hass,context(),[proposal],['light.saved'])
    assert 'light.saved' not in panel.entry.options['approved']
    assert result['counts']['approved']==1
    with pytest.raises(WorkspaceError): view(context(),['missing'])


def test_missing_object_approval_can_be_removed_and_reassigned_in_one_submission():
    hass, panel, context, proposal = fixture()
    eid = proposal["entity_id"]
    panel.entry.options["approved"][eid] = {"uid": "1.999", "fingerprint": "old"}
    missing = next(o for o in view(context())["objects"] if o["uid"] == "1.999")
    assert missing["status"] == "attention" and not missing["saved"][0]["valid"]
    preview = view(context(), [eid])
    assert next(o for o in preview["objects"] if o["uid"] == "1.999")["saved"][0]["removing"]
    saved = apply_draft(hass, context(), [proposal], [eid])
    assert all(o["uid"] != "1.999" for o in saved["objects"])
    assert panel.entry.options["approved"][eid]["uid"] == "1.1"


def test_add_to_panel_and_approve_writes_sync_target_and_approval_together():
    hass,panel,context,proposal=fixture()
    panel.entry.options['sync_targets']={'area_id':['room'],'exclude':{'entity_id':['light.outside','light.other']}}
    outside=next(o for o in view(context())['objects'] if o['uid']=='1.4')['candidates'][0]
    assert outside['can_approve'] and outside['adds_to_panel'] and not outside['issues']
    apply_draft(hass,context(),[{'entity_id':'light.outside','uid':'1.4','fingerprint':'outside'}],[])
    options=panel.entry.options
    assert options['approved']['light.outside']=={'uid':'1.4','fingerprint':'outside'}
    assert options['sync_targets']=={'area_id':['room'],'entity_id':['light.outside'],'exclude':{'entity_id':['light.other']}}
    assert hass.config_entries.async_update_entry.call_count==1


def test_exception_approval_needs_explicit_consent_and_capable_panel():
    hass,panel,context,proposal=fixture()
    partial=next(o for o in view(context())['objects'] if o['uid']=='1.2')['candidates'][0]
    # Fixture 1.2 differs in switch feedback, which can never be left out.
    assert partial['exceptions'] is None and not partial['can_approve']
    from custom_components.dahoam import model
    base=model.review('light.test', config(), channels())[0]
    ct=dict(base, uid='1.6', entity_id='light.ct', fingerprint='ct', status='partial', conflicts=['color_temp_state'], matching=['switch','switch_state'],
            missing=[], extra=[], warnings=[], addresses={'color_temp_state':{'ha':[3848],'knx':[3847]}})
    ct['exceptions']=model.exceptions_for(ct)
    assert ct['exceptions']==['color_temp_state']
    report=context()['report']
    report['candidates'].append(dict(ct, supports_exceptions=False))
    report['knx_objects'].append(dict(uid='1.6', name='CT', function='9', ets_channel=True, roles=['switch'], unknown=[]))
    panel.inventory['1.6']={'title':'CT','ofun':'9'}
    def ctx(supports):
        c=context(); c['report']=copy.deepcopy(report); c['report']['candidates'][-1]['supports_exceptions']=supports; return c
    old_app=next(o for o in view(ctx(False))['objects'] if o['uid']=='1.6')['candidates'][0]
    assert not old_app['can_approve'] and any('updated panel app' in i for i in old_app['issues'])
    row=next(o for o in view(ctx(True))['objects'] if o['uid']=='1.6')['candidates'][0]
    assert row['can_approve'] and row['exceptions']==['color_temp_state'] and row['exception_labels']
    bare={'entity_id':'light.ct','uid':'1.6','fingerprint':'ct'}
    with pytest.raises(WorkspaceError, match='left out'): apply_draft(hass,ctx(True),[bare],[])
    with pytest.raises(WorkspaceError, match='left out'): apply_draft(hass,ctx(True),[dict(bare,exceptions=['color_temp'])],[])
    apply_draft(hass,ctx(True),[dict(bare,exceptions=['color_temp_state'])],[])
    assert panel.entry.options['approved']['light.ct']=={'uid':'1.6','fingerprint':'ct','exceptions':['color_temp_state']}
    sent=model.approved_mappings(ctx(True)['report'], panel.entry.options['approved'])
    ct_sent=next(m for m in sent if m['entity_id']=='light.ct')
    assert ct_sent['status']=='exact_with_exceptions' and ct_sent['exceptions']==['color_temp_state']


def test_outdated_approval_of_the_same_pair_is_renewed_in_one_submission():
    hass,panel,context,proposal=fixture()
    # A project re-import changed the evidence fingerprint of the saved light.saved -> 1.3 approval.
    panel.entry.options['approved']['light.saved']['fingerprint']='before-reimport'
    saved=next(o for o in view(context())['objects'] if o['uid']=='1.3')
    candidate=saved['candidates'][0]
    assert not saved['saved'][0]['valid'] and candidate['renew'] and candidate['can_approve'] and not candidate['approved']
    renewal={'entity_id':'light.saved','uid':'1.3','fingerprint':'saved'}
    result=apply_draft(hass,context(),[renewal],[])
    assert panel.entry.options['approved']['light.saved']=={'uid':'1.3','fingerprint':'saved'}
    assert next(o for o in result['objects'] if o['uid']=='1.3')['saved'][0]['valid']
    # Renewal never reassigns: the same entity cannot take a different object while approved elsewhere.
    hass,panel,context,proposal=fixture()
    panel.entry.options['approved']['light.test']={'uid':'1.9','fingerprint':'old'}
    assert not next(o for o in view(context())['objects'] if o['uid']=='1.1')['candidates'][0]['can_approve']
    with pytest.raises(WorkspaceError): apply_draft(hass,context(),[proposal],[])
    # A current (valid) approval is not offered for renewal.
    hass,panel,context,proposal=fixture()
    assert not next(o for o in view(context())['objects'] if o['uid']=='1.3')['candidates'][0]['renew']


@pytest.mark.asyncio
async def test_prepare_rejects_changes_during_async_evidence_loading():
    hass,panel,context,proposal=fixture()
    async def changing(*args):
        panel.entry.options['user_id']='changed-during-read'
        return context()['report']
    with patch('custom_components.dahoam.mapping_workspace.mapping_review',changing):
        with pytest.raises(WorkspaceError):await prepare(hass,panel)


def test_workspace_protocol_requires_an_admin_for_reads_and_writes():
    connection=SimpleNamespace(user=SimpleNamespace(is_admin=False))
    for handler in (workspace_get,workspace_submit):
        with pytest.raises(Unauthorized): handler(None,connection,{})


@pytest.mark.asyncio
async def test_prepare_rejects_sync_membership_changes_during_loading():
    hass,panel,context,proposal=fixture()
    snapshot=panel.snapshot(None)
    panel.snapshot=Mock(side_effect=[snapshot, {'entities': []}])
    with patch('custom_components.dahoam.mapping_workspace.mapping_review',AsyncMock(return_value=context()['report'])):
        with pytest.raises(WorkspaceError,match='Sync membership changed'):await prepare(hass,panel)
