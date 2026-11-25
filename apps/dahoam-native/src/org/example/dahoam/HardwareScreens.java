package org.example.dahoam;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;

import static org.example.dahoam.Widgets.*;

/** Hardware buttons, LED lighting and the rotary knob. */
abstract class HardwareScreens extends EntitySettingsScreens {
    private boolean rotaryAllowed() {
        return (isEmulator()||rotaryInput!=null&&rotaryInput.active())&&rotaryResumed&&hasWindowFocus()&&!modal&&!keyboardShown()
                &&displayController!=null&&!displayController.isBlank()&&SystemClock.elapsedRealtime()>=rotaryWakeUntil;
    }

    private boolean buttonUiActive() {
        return rotaryResumed&&hasWindowFocus();
    }

    private boolean buttonsAllowed() {
        return !modal&&displayController!=null&&(!rotaryResumed||!keyboardShown())
                &&(isEmulator()?rotaryResumed:rotaryInput!=null&&rotaryInput.active()
                &&(rotaryResumed||hardwareOwner!=null&&hardwareOwner.owned()));
    }

    private ButtonPrefs buttonPrefs() {
        return new ButtonPrefs(config.data.optJSONObject("buttons"));
    }

    Map<String, String> hardwareKnxState(String uid) {
        Map<String, String> state=new HashMap<>();
        for (String key:Arrays.asList("a01", "a02", "a03", "a04", "a05", "a06", "a07", "a08", "a09")) state.put(key, knx.state(uid, key));
        return state;
    }

    private List<ButtonActions.Option> buttonOptions(String target) {
        if (CardButtons.target(target)) return CardButtons.options(CardButtons.find(config, target));
        String route=rotaryRoute(target);
        if (route.startsWith("ha:")) return ButtonActions.ha(route.substring(3), ha.states.get(route.substring(3)));
        if (route.startsWith("knx:")) return ButtonActions.knx(knx.metadata(route.substring(4)), hardwareKnxState(route.substring(4)));
        return new ArrayList<>();
    }

    private List<String> hardwareTargets() {
        List<String> targets=new ArrayList<>();
        Iterator<String> ids=config.haEntities().keys();
        while (ids.hasNext()) {
            String id=ids.next();
            JSONObject model=config.haEntities().optJSONObject(id);
            if (EntitySync.inSettings(model)&&!model.optBoolean("disabled")) targets.add("ha:"+id);
        }
        for (String uid:visibleKnxIds()) if (mappedOwner(uid).isEmpty()) targets.add("knx:"+uid);
        JSONArray cards=config.data.optJSONArray("ha_cards");
        for (int i=0;cards!=null&&i<cards.length();i++) {
            String target=CardButtons.target(cards.optJSONObject(i));
            if (!target.isEmpty()) targets.add(target);
        }
        targets.sort((a, b)->rotaryName(a).compareToIgnoreCase(rotaryName(b)));
        return targets;
    }

    private void hardwareFeedback(String message) {
        if (rotaryHint==null||Feedback.active()) return;
        rotaryHint.setText(message);
        rotaryHint.setTextColor(CYAN);
        rotaryHint.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideRotary);
        handler.postDelayed(hideRotary, 2200);
    }

    private String buttonRoute(String target) {
        if (!CardButtons.target(target)) return rotaryRoute(target);
        JSONObject card=CardButtons.find(config, target);
        if (card!=null&&ha.cardReady(card)) return CardButtons.route(card, ha.connectedAt);
        // Session 0 marks the local KNX route; it never equals an HA session, so a held press
        // cannot carry over when HA reconnects (or drops) mid-press.
        return roomLightingLocal(card)?CardButtons.route(card, 0):"";
    }

    boolean buttonKnxAllowed(String uid, String key, String value) {
        if (!layoutEditScope.isEmpty()) return false;
        if (!knx.live()||knx.busy(uid)&&!Capabilities.stop(knx.metadata(uid), key, value)) return false;
        JSONObject meta=knx.metadata(uid);
        int protection=meta.optString("ofun").equals("19")?31:0;
        try {
            protection=Integer.parseInt(knx.state(uid, "a08"));
        } catch (Exception ignored) {
            Logs.ignored("HardwareScreens.buttonKnxAllowed", ignored);
        }
        return Capabilities.allowed(meta, key, value, protection);
    }

    private void initButtons() {
        hardwareButtons=new ButtonController(new ButtonController.Host() {
            public ButtonController.Capture capture(int number) {
                if (!buttonsAllowed()) return null;
                boolean active=buttonUiActive();
                if (active&&displayController.isBlank()) {
                    rotary.cancel();
                    rotaryWakeUntil=SystemClock.elapsedRealtime()+400;
                    displayController.wake();
                } else if (active) {
                    displayController.activity();
                }
                String focus=active?(isEmulator()&&buttonPreviewFocus!=null?buttonPreviewFocus:rotaryFocus()):"";
                try {
                    JSONObject shortAction=new JSONObject(buttonPrefs().resolve(focus, number, false).toString()),
                            longAction=new JSONObject(buttonPrefs().resolve(focus, number, true).toString());
                    return new ButtonController.Capture(active?rotaryScreen():"", shortAction, buttonRoute(shortAction.optString("target")),
                            longAction, buttonRoute(longAction.optString("target")));
                } catch (Exception ignored) {
                    return null;
                }
            }
            public void fire(ButtonController.Capture capture, boolean hold) {
                boolean active=buttonUiActive();
                if (!buttonsAllowed()||!capture.scope.equals(active?rotaryScreen():"")) return;
                if (rotary!=null) rotary.cancel();
                JSONObject binding=hold?capture.longAction:capture.shortAction;
                String route=hold?capture.longRoute:capture.shortRoute;
                if (!executeButton(binding, route)&&active) hardwareFeedback(binding.optString("type")
                        .equals("none")?"Taste nicht belegt":"Aktion gerade nicht verfügbar");
            }
        });
    }

    private boolean executeButton(JSONObject binding, String capturedRoute) {
        String type=binding.optString("type"), target=binding.optString("target");
        if (type.equals("none")) return false;
        if (!type.equals("command")&&!buttonUiActive()) return false;
        if (type.equals("home")) {
            go("home");
            return true;
        }
        if (type.equals("back")) {
            if (page.equals("detail")) closeDetails();
            else if (!page.equals("home")) go("home");
            return true;
        }
        if (type.equals("open_room")) {
            if (Config.find(config.rooms(), target)==null) return false;
            room=target;
            page="room";
            displayOffset=0;
            render();
            return true;
        }
        if (type.equals("open_entity")) {
            if (CardButtons.target(target)) {
                JSONObject card=CardButtons.find(config, target);
                if (card==null) return false;
                openDetails(card);
                return true;
            }
            if (target.startsWith("ha:")&&config.haEntities().has(target.substring(3))) openDetails(data("entity_id", target.substring(3)));
            else if (target.startsWith("knx:")&&knx.ids().contains(target.substring(4))) openDetails(data("knx_only", target.substring(4)));
            else return false;
            return true;
        }
        if (type.equals("command")&&CardButtons.target(target)) {
            if (capturedRoute.isEmpty()||!capturedRoute.equals(buttonRoute(target))) return false;
            JSONObject card=CardButtons.find(config, target);
            String action=roomLightingAction(card, binding.optString("action"));
            if (action.isEmpty()||!roomLightingSend(card, action, null, null)) return false;
            try {
                writeDiagnostic("button-preview.json", new JSONObject().put("binding", binding).put("route", capturedRoute)
                        .put("status", "requested").put("interaction_test", knx.interactionTest));
            } catch (Exception ignored) {
                Logs.ignored("HardwareScreens.executeButton", ignored);
            }
            return true;
        }
        if (!type.equals("command")||!capturedRoute.equals(rotaryRoute(target))||!capturedRoute.startsWith("ha:")
                &&!capturedRoute.startsWith("knx:")) return false;
        try {
            ButtonActions.Command command;
            boolean haRoute=capturedRoute.startsWith("ha:");
            String id=capturedRoute.substring(haRoute?3:4);
            if (haRoute) command=ButtonActions.haCommand(id, ha.states.get(id), binding.optString("action"));
            else if (capturedRoute.startsWith("knx:")) command=ButtonActions.knxCommand(knx.metadata(id), hardwareKnxState(id),
                    binding.optString("action"));
            else return false;
            if (command==null) return false;
            if (command.control!=null) {
                RotaryController.Binding numeric=new RotaryController.Binding(target, capturedRoute, rotaryScreen(), command.control);
                if (!sendHardwareNumber(numeric, command.number)) return false;
                hardwareFeedback(rotaryName(target)+" · "+command.control.label+" → "+command.control.display(command.number));
                return true;
            }
            if (haRoute) {
                if (ha.busy(id)&&!command.service.equals("stop_cover")||!haCan(id, command.service, command.data)) return false;
            } else if (!buttonKnxAllowed(id, command.key, command.value)) return false;
            Runnable send=()->{
                if (!isEmulator()&&(rotaryInput==null||!rotaryInput.active())||!capturedRoute.equals(rotaryRoute(target))) return;
                if (haRoute) {
                    if (ha.busy(id)&&!command.service.equals("stop_cover")||!haCan(id, command.service, command.data)) return;
                    haSend(id, command.service, command.data);
                } else {
                    if (!buttonKnxAllowed(id, command.key, command.value)) return;
                    knx.command(id, command.key, command.value);
                }
                try {
                    writeDiagnostic("button-preview.json", new JSONObject().put("binding", binding).put("route", capturedRoute)
                            .put("status", "requested").put("interaction_test", knx.interactionTest));
                } catch (Exception ignored) {
                    Logs.ignored("HardwareScreens.executeButton", ignored);
                }
            };
            if (command.confirm) {
                if (!buttonUiActive()) return false;
                modal=true;
                new AlertDialog.Builder(this).setTitle("Aktion ausführen?").setMessage(rotaryName(target))
                        .setPositiveButton("Ausführen", (dialog, which)->send.run()).setNegativeButton("Abbrechen", null)
                        .setOnDismissListener(dialog->{
                    modal=false;
                    changed();
                }).show();
            } else send.run();
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    void buttonFrame(int number, String value) {
        if (!isEmulator()||hardwareButtons==null) return;
        hardwareButtons.frame(Protocol.parse(Protocol.frame(1, "octrl", "uid=1."+number+",ofun=1,a01="+value)));
    }

    void simulateButton(int number, boolean hold, String focus) {
        if (!isEmulator()) return;
        buttonPreviewFocus=focus;
        buttonFrame(number, "1");
        buttonPreviewFocus=null;
        handler.postDelayed(()->buttonFrame(number, "2"), hold?750:120);
    }

    private String buttonActionLabel(String target, String action) {
        for (ButtonActions.Option option:buttonOptions(target)) if (option.id.equals(action)) return option.label;
        for (String numeric:RotaryPrefs.ACTIONS) if (action.equals(numeric+"_up")
                ||action.equals(numeric+"_down")) return rotaryActionLabel(numeric)+(action.endsWith("_up")?" erhöhen":" verringern");
        switch (action) {
            case "toggle":
                return "Ein / Aus umschalten";
            case "on":
                return "Einschalten";
            case "off":
                return "Ausschalten";
            case "open":
                return "Öffnen";
            case "close":
                return "Schließen";
            case "stop":
                return "Stopp";
            case "play":
                return "Wiedergabe starten";
            case "pause":
                return "Pause";
            case "next":
                return "Nächster Titel";
            case "previous":
                return "Vorheriger Titel";
            case "mute":
                return "Stummschaltung";
            case "short_action":
                return "Kurz ausführen · mit Bestätigung";
            case "long_action":
                return "Lang ausführen · mit Bestätigung";
            case "activate":
                return "Ausführen · mit Bestätigung";
            default:
                return "Nicht verfügbar";
        }
    }

    private String buttonSummary(String focus, int number, boolean hold) {
        JSONObject binding=buttonPrefs().local(focus, number, hold);
        if (binding.optString("type").equals("general")) return "Allgemein · "+buttonDescription(buttonPrefs().local("", number, hold));
        return buttonDescription(binding);
    }

    private String buttonDescription(JSONObject binding) {
        String target=binding.optString("target");
        switch (binding.optString("type")) {
            case "home":
                return "Zuhause öffnen";
            case "back":
                return "Zurück";
            case "open_room":
                JSONObject room=Config.find(config.rooms(), target);
                return "Raum öffnen · "+(room==null?"Nicht verfügbar":room.optString("name"));
            case "open_entity":
                return "Gerät öffnen · "+rotaryName(target);
            case "command":
                return rotaryName(target)+" · "+buttonActionLabel(target, binding.optString("action"));
            default:
                return "Nicht belegt";
        }
    }

    private boolean saveButtons(JSONObject prefs) {
        try {
            savePreferences("buttons", prefs);
            if (hardwareButtons!=null) hardwareButtons.cancel();
            if (rotary!=null) rotary.cancel();
            return true;
        } catch (Exception ignored) {
            message("Tastenbelegung konnte nicht gespeichert werden");
            return false;
        }
    }

    private String hardwareTargetDetail(String target) {
        if (CardButtons.target(target)) {
            JSONObject card=CardButtons.find(config, target);
            return card==null?"Virtuelle Beleuchtung · nicht verfügbar"
                    :config.roomName("ha:"+card.optString("room"))+" · Virtuelle Beleuchtung · Home Assistant";
        }
        if (target.isEmpty()) return "Gilt auf Übersichten und ohne eigene Gerätebelegung";
        if (target.startsWith("ha:")) {
            String id=target.substring(3);
            JSONObject model=entityModel(id);
            return config.roomName(model.optString("room"))+" · "+(EntitySync.source(model)
                    .equals("knx")?"KNX lokal":"Home Assistant")+" · "+id;
        }
        String uid=target.startsWith("knx:")?target.substring(4):target;
        return config.roomName(config.binding(uid).optString("room"))+" · KNX · "+uid;
    }

    private void pickHardwareTarget(String title, List<String> targets, String selected, String emptyLabel,
            java.util.function.Consumer<String> picked) {
        List<PickerSearch.Item> items=new ArrayList<>();
        for (String target:targets) items.add(new PickerSearch.Item(target, target.isEmpty()?emptyLabel:rotaryName(target),
                hardwareTargetDetail(target)));
        if (!selected.isEmpty()
                &&!targets.contains(selected)) items.add(new PickerSearch.Item(selected, rotaryName(selected),
                "Gespeicherte Auswahl · derzeit nicht verfügbar · "+selected));
        boolean priorModal=modal;
        modal=true;
        SearchPicker.show(this, title, items, selected, picked, ()->{
            modal=priorModal;
            if (!priorModal) changed();
        });
    }

    private void configureButton(String focus, int number, boolean hold) {
        if (hardwareButtons!=null) hardwareButtons.cancel();
        if (rotary!=null) rotary.cancel();
        JSONObject old=buttonPrefs().local(focus, number, hold);
        final String[] type={old.optString("type", "none")},
                device={old.optString("type").equals("open_room")?focus:old.optString("target", focus)},
                roomTarget={old.optString("type").equals("open_room")?old.optString("target"):""}, action={old.optString("action")};
        LinearLayout panel=form();
        panel.addView(text(this,
                focus.isEmpty()?"Allgemein · gilt ohne eigene Gerätebelegung":"Nur bei geöffnetem Gerät: "+rotaryName(focus), 14, MUTED));
        gap(panel, 14);
        LinearLayout kinds=column(this);
        panel.addView(kinds);
        LinearLayout fields=column(this);
        panel.addView(fields);
        gap(panel, 12);
        LinearLayout preview=card(this);
        preview.setBackground(outline(BG, dp(this, 12)));
        panel.addView(preview);
        AlertDialog dialog=settingsDialog(this).setTitle(physicalButtonLabel(number)+" · "+(hold?"Lang drücken":"Kurz drücken"))
                .setView(scrollForm(panel)).setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null).create();
        final Runnable[] update={null};
        update[0]=()->{
            kinds.removeAllViews();
            fields.removeAllViews();
            preview.removeAllViews();
            kinds.addView(text(this, "1 · WAS SOLL DIE TASTE TUN?", 12, MUTED));
            gap(kinds, 8);
            String[][] choices={{"command", "Gerät steuern"},{"open_entity", "Gerät öffnen"},{"open_room", "Raum öffnen"},{"home",
                    "Zuhause"},{"back", "Zurück"},{"none", "Nicht belegt"}};
            if (!focus.isEmpty()) {
                TextView inherit=button(this, "Allgemeine Belegung übernehmen", ()->{
                    type[0]="general";
                    update[0].run();
                });
                inherit.setSelected(type[0].equals("general"));
                inherit.setTextColor(type[0].equals("general")?CYAN:TEXT);
                inherit.setBackground(outline(type[0].equals("general")?NAV:PANEL, dp(this, 12)));
                kinds.addView(inherit, new LinearLayout.LayoutParams(-1, -2));
                gap(kinds, 6);
            }
            for (int rowIndex=0;rowIndex<2;rowIndex++) {
                LinearLayout line=row(this);
                for (int col=0;col<3;col++) {
                    String[] choice=choices[rowIndex*3+col];
                    boolean selected=type[0].equals(choice[0]);
                    TextView option=button(this, (selected?"✓  ":"")+choice[1], ()->{
                        type[0]=choice[0];
                        update[0].run();
                    });
                    option.setContentDescription("Aktion: "+choice[1]);
                    option.setSelected(selected);
                    option.setTextColor(selected?CYAN:TEXT);
                    option.setBackground(outline(selected?NAV:PANEL, dp(this, 12)));
                    LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0, -2, 1);
                    size.rightMargin=dp(this, 6);
                    size.bottomMargin=dp(this, 6);
                    line.addView(option, size);
                }
                kinds.addView(line);
            }
            boolean roomType=type[0].equals("open_room"), needsTarget=roomType||type[0].equals("command")||type[0].equals("open_entity");
            String selected=roomType?roomTarget[0]:device[0];
            if (needsTarget) {
                gap(fields, 12);
                fields.addView(text(this, roomType?"2 · RAUM AUSWÄHLEN":"2 · GERÄT AUSWÄHLEN", 12, MUTED));
                gap(fields, 6);
                JSONObject roomModel=roomType?Config.find(config.rooms(), selected):null;
                String label=selected.isEmpty()?(roomType?"Raum suchen und auswählen":"Gerät suchen und auswählen"):roomType
                        ?(roomModel==null?"Gespeicherter Raum · nicht verfügbar":roomModel.optString("name")):rotaryName(selected);
                TextView target=button(this, label+"  ›", ()->{
                    if (roomType) {
                        List<PickerSearch.Item> rooms=new ArrayList<>();
                        for (int i=0;i<config.rooms().length();i++) {
                            JSONObject r=config.rooms().optJSONObject(i);
                            rooms.add(new PickerSearch.Item(r.optString("id"),
                                    r.optString("name"), (Config.find(config.floors(), r.optString("floor"))==null?"Ohne Etage"
                                    :Config.find(config.floors(), r.optString("floor")).optString("name"))));
                        }
                        SearchPicker.show(this, "Raum auswählen", rooms, roomTarget[0], id->{
                            roomTarget[0]=id;
                            update[0].run();
                        }, ()->{});
                    }
                    else {
                        List<String> targets=hardwareTargets();
                        if (type[0].equals("command")) targets.removeIf(id->buttonOptions(id).isEmpty());
                        pickHardwareTarget("Gerät auswählen", targets, device[0], "Nicht belegt", id->{
                            if (!device[0].equals(id)) {
                                device[0]=id;
                                action[0]="";
                            }
                            update[0].run();
                        });
                    }
                });
                target.setContentDescription("Tastenziel auswählen");
                fields.addView(target, new LinearLayout.LayoutParams(-1, -2));
                if (!selected.isEmpty()&&!roomType) {
                    gap(fields, 5);
                    fields.addView(text(this, hardwareTargetDetail(selected), 12, MUTED));
                }
            }
            if (type[0].equals("command")) {
                gap(fields, 12);
                fields.addView(text(this, "3 · FUNKTION AUSWÄHLEN", 12, MUTED));
                gap(fields, 6);
                List<ButtonActions.Option> options=buttonOptions(device[0]);
                List<String> ids=new ArrayList<>(), labels=new ArrayList<>();
                for (ButtonActions.Option option:options) {
                    ids.add(option.id);
                    labels.add(option.label);
                }
                boolean retained=!action[0].isEmpty()&&device[0].equals(old.optString("target"))&&action[0].equals(old.optString("action"));
                if (retained&&!ids.contains(action[0])) {
                    ids.add(action[0]);
                    labels.add(buttonActionLabel(device[0], action[0])+" · derzeit nicht verfügbar");
                }
                TextView function=button(this,
                        action[0].isEmpty()?"Funktion auswählen  ›":buttonActionLabel(device[0], action[0])+"  ›", ()->{
                    AlertDialog functionDialog=settingsDialog(this).setTitle("Funktion auswählen")
                            .setSingleChoiceItems(labels.toArray(new String[0]), ids.indexOf(action[0]), (d, w)->{
                        action[0]=ids.get(w);
                        d.dismiss();
                        update[0].run();
                    }).setNegativeButton("Abbrechen", null).show();
                    functionDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(MUTED);
                });
                function.setContentDescription("Tastenfunktion auswählen");
                function.setEnabled(!ids.isEmpty());
                fields.addView(function, new LinearLayout.LayoutParams(-1, -2));
                if (ids.isEmpty()) {
                    gap(fields, 6);
                    fields.addView(text(this,
                            device[0].isEmpty()?"Wähle zuerst ein Gerät.":"Für dieses Gerät sind derzeit keine passenden Funktionen verfügbar.",
                            12, MUTED));
                }
            }
            JSONObject draft=ButtonPrefs.object(type[0]);
            try {
                draft.put("target", selected).put("action", action[0]);
            } catch (Exception ignored) {
                Logs.ignored("HardwareScreens.configureButton", ignored);
            }
            boolean complete=!needsTarget||!selected.isEmpty();
            complete&=!type[0].equals("command")||!action[0].isEmpty();
            preview.addView(text(this, "SO WIRD DIE TASTE BELEGT", 12, MUTED));
            gap(preview, 6);
            preview.addView(text(this, complete
                    ?(type[0].equals("general")?"Allgemein · "+buttonDescription(buttonPrefs()
                    .local("", number, hold)):buttonDescription(draft)):"Bitte Ziel und Funktion auswählen", 16, TEXT));
            gap(preview, 6);
            preview.addView(text(this, hold?"Einmal ausführen nach längerem Drücken (ab 0,5 s).":"Einmal ausführen beim kurzen Loslassen.",
                    12, MUTED));
            if (dialog.getButton(AlertDialog.BUTTON_POSITIVE)!=null) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(complete);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setAlpha(complete?1f:.4f);
            }
        };
        update[0].run();
        showForm(dialog, ()->{
            try {
                JSONObject binding=ButtonPrefs.object(type[0]);
                if (Arrays.asList("open_entity", "open_room", "command").contains(type[0])) {
                    String target=type[0].equals("open_room")?roomTarget[0]:device[0];
                    if (target.isEmpty()) {
                        message("Bitte ein Ziel auswählen");
                        return;
                    }
                    binding.put("target", target);
                }
                if (type[0].equals("command")) {
                    if (action[0].isEmpty()) {
                        message("Bitte eine passende Funktion auswählen");
                        return;
                    }
                    binding.put("action", action[0]);
                }
                JSONObject prefs=new JSONObject(buttonPrefs().data.toString()), group;
                if (focus.isEmpty()) {
                    group=prefs.optJSONObject("general");
                    if (group==null) {
                        group=new JSONObject();
                        prefs.put("general", group);
                    }
                } else {
                    JSONObject devices=prefs.optJSONObject("devices");
                    if (devices==null) {
                        devices=new JSONObject();
                        prefs.put("devices", devices);
                    }
                    group=devices.optJSONObject(focus);
                    if (group==null) {
                        group=new JSONObject();
                        devices.put(focus, group);
                    }
                }
                if (type[0].equals("general")) group.remove(ButtonPrefs.slot(number, hold));
                else group.put(ButtonPrefs.slot(number, hold), binding);
                ButtonPrefs.validate(prefs);
                if (saveButtons(prefs)) {
                    dialog.dismiss();
                    render();
                }
            } catch (Exception ignored) {
                message("Tastenbelegung konnte nicht gespeichert werden");
            }
        }, 790);
        update[0].run();
    }

    private void hardwareBindings(LinearLayout body) {
        body.removeAllViews();
        LinearLayout intro=column(this);
        intro.addView(heading("devices", "Vier physische Tasten", "Kurz und lang unabhängig voneinander belegen", CYAN));
        gap(intro, 8);
        intro.addView(text(this,
                hardwareContext.isEmpty()?"Allgemein gilt auf Übersichten. Für ein geöffnetes Gerät kannst du eine eigene Belegung wählen.":"Für dieses Gerät überschreiben eigene Aktionen die allgemeine Belegung. „Nicht belegt“ schaltet eine Aktion hier aus.",
                13, MUTED));
        body.addView(intro);
        gap(body, 16);
        for (int pair=0;pair<2;pair++) {
            LinearLayout line=row(this);
            line.setGravity(Gravity.TOP);
            for (int side=0;side<2;side++) {
                final int number=pair*2+side+1;
                LinearLayout tile=card(this);
                String label=physicalButtonLabel(number);
                tile.addView(text(this, label, 19, TEXT));
                gap(tile, 10);
                for (boolean hold:new boolean[]{false, true}) {
                    JSONObject local=buttonPrefs().local(hardwareContext, number, hold);
                    TextView edit=button(this, (hold?"Lang drücken":"Kurz drücken")+"  ›\n"+buttonSummary(hardwareContext, number, hold),
                            ()->configureButton(hardwareContext, number, hold));
                    edit.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
                    edit.setTextColor(TEXT);
                    android.text.SpannableString actionLabel=new android.text.SpannableString(edit.getText());
                    int summaryStart=actionLabel.toString().indexOf("\n")+1;
                    actionLabel.setSpan(new android.text.style.ForegroundColorSpan(MUTED), summaryStart, actionLabel.length(),
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    edit.setText(actionLabel);
                    edit.setContentDescription(label+" "+(hold?"lang":"kurz")+" konfigurieren");
                    LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1, -2);
                    size.bottomMargin=dp(this, 6);
                    tile.addView(edit, size);
                }
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0, -2, 1);
                size.rightMargin=dp(this, side==0?12:0);
                line.addView(tile, size);
            }
            body.addView(line);
            gap(body, 12);
        }
        RotaryPrefs prefs=rotaryPrefs();
        LinearLayout knob=card(this);
        String mode=hardwareContext.isEmpty()?prefs.generalAction():CardButtons.target(hardwareContext)?"general":prefs.focused(hardwareContext);
        String summary=hardwareContext.isEmpty()?(prefs.generalTarget().isEmpty()
                ||mode.equals("none")?"Noch nicht belegt":rotaryName(prefs.generalTarget())+" · "+rotaryActionLabel(mode)):rotaryActionLabel(mode);
        knob.addView(heading("knob", "Drehrad", summary, CYAN));
        gap(knob, 12);
        knob.addView(button(this, "Drehrad-Belegung wählen", ()->configureRotary(hardwareContext)));
        body.addView(knob);
        gap(body, 16);
        if (isEmulator()) {
            LinearLayout test=card(this);
            test.addView(heading("devices", "Ausprobieren", "Tastenbelegung des gewählten Kontexts", BLUE));
            gap(test, 12);
            for (boolean hold:new boolean[]{false, true}) {
                LinearLayout row=row(this);
                for (int i=1;i<=4;i++) {
                    final int number=i;
                    row.addView(button(this, i+(hold?" lang":" kurz"), ()->simulateButton(number, hold, hardwareContext)),
                            new LinearLayout.LayoutParams(0, -2, 1));
                }
                test.addView(row);
            }
            body.addView(test);
            gap(body, 16);
        }
    }

    LightingPrefs lightingPrefs() {
        return new LightingPrefs(config.data.optJSONObject("lighting"));
    }

    private Boolean lightingState(String target) {
        if (CardButtons.target(target)) {
            JSONObject card=CardButtons.find(config, target);
            if (card==null||!ha.cardReady(card)&&!roomLightingLocal(card)) return null;
            String value=roomLightingPower(card);
            return value.equals("on")?Boolean.TRUE:value.equals("off")?Boolean.FALSE:null;
        }
        String route=rotaryRoute(target);
        if (route.startsWith("knx:")) {
            String uid=route.substring(4), fun=knx.metadata(uid).optString("ofun");
            if (!knx.live()||!Capabilities.light(fun)&&!KnxTypes.music(fun)) return null;
            String value=knx.state(uid, KnxTypes.music(fun)?"a02":"a01");
            return "1".equals(value)?Boolean.TRUE:"0".equals(value)?Boolean.FALSE:null;
        }
        if (route.startsWith("ha:")) {
            String entity=route.substring(3);
            if (!ha.ready) return null;
            String domain=EntitySync.domain(entity);
            JSONObject state=ha.states.get(entity);
            if (state==null) return null;
            String value=state.optString("state");
            if (Arrays.asList("light", "switch", "input_boolean", "fan")
                    .contains(domain)) return value.equals("on")?Boolean.TRUE:value.equals("off")?Boolean.FALSE:null;
            if (domain.equals("media_player")) return value.equals("playing")?Boolean.TRUE:Arrays.asList("paused", "idle", "off", "standby")
                    .contains(value)?Boolean.FALSE:null;
        }
        return null;
    }

    int[] lightingColors() {
        Boolean[] states=new Boolean[4];
        String focus=rotaryFocus();
        for (int i=0;i<4;i++) {
            JSONObject binding=buttonPrefs().resolve(focus, i+1, false);
            if (!Arrays.asList("command", "open_entity").contains(binding.optString("type"))) {
                JSONObject hold=buttonPrefs().resolve(focus, i+1, true);
                if (Arrays.asList("command", "open_entity").contains(hold.optString("type"))) binding=hold;
            }
            states[i]=Arrays.asList("command", "open_entity")
                    .contains(binding.optString("type"))?lightingState(binding.optString("target")):Boolean.TRUE;
        }
        return lightingPrefs()
                .colors(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), displayController!=null&&displayController.isBlank(), states);
    }

    private void lightingSettings() {
        String status=isEmulator()?"Vorschau · kein Erweiterungsmodul":knx.interactionTest?"Testmodus · keine LED-Ausgabe"
                :rotaryInput.lightingStatus();
        JSONObject remotePrefs=config.data.optJSONObject("lighting_remote");
        if (remotePrefs!=null&&remotePrefs.optJSONObject("overrides")!=null&&remotePrefs.optJSONObject("overrides")
                .length()>0) status+=" · HA steuert "+remotePrefs.optJSONObject("overrides")
                .length()+" LEDs (zurück mit Effekt Panel default)";
        LightingSettings.append(this, content, new LightingSettings.Host() {
            public LightingPrefs prefs() {
                return lightingPrefs();
            }
            public boolean save(JSONObject value) {
                try {
                    savePreferences("lighting", value);
                    LightingPrefs prefs=lightingPrefs();
                    rotaryInput.lighting(lightingColors(), config.data.has("lighting"));
                    return true;
                } catch (Exception failure) {
                    message("LED-Einstellungen konnten nicht gespeichert werden");
                    return false;
                }
            }
            public void modal(boolean active) {
                modal=active;
                if (!active) render();
            }
        }, lightingColors(), status);
    }

    private RotaryPrefs rotaryPrefs() {
        return new RotaryPrefs(config.data.optJSONObject("rotary"));
    }

    String rotaryFocus() {
        if (!page.equals("detail")||detailCard==null) return "";
        if (RoomLighting.is(detailCard)) return CardButtons.target(detailCard);
        if (detailCard.has("knx_only")) return "knx:"+detailCard.optString("knx_only");
        String entity=detailCard.optString("entity_id");
        return entity.isEmpty()?"":"ha:"+entity;
    }

    String rotaryScreen() {
        return page+":"+room+":"+homeTopic+":"+filter+":"+focusDevice+":"+inventoryDomain+":"+settingsTab+":"+rotaryFocus();
    }

    private String rotaryRoute(String target) {
        if (target.startsWith("knx:")) return target;
        if (!target.startsWith("ha:")) return "";
        String entity=target.substring(3);
        JSONObject model=entityModel(entity);
        if (model.length()==0||model.optBoolean("disabled")||model.optBoolean("removed")) return "";
        String source=EntitySync.source(model);
        return source.equals("knx")?"knx:"+model.optString("knx_uid"):source.equals("ha")?target:"";
    }

    private List<RotaryModel.Control> rotaryControls(String target) {
        String route=rotaryRoute(target);
        if (route.startsWith("knx:")) {
            String uid=route.substring(4);
            if (!knx.ids().contains(uid)) return new ArrayList<>();
            Map<String, String> values=new HashMap<>();
            for (String key:Arrays.asList("a01", "a02", "a03", "a04", "a05", "a06", "a07", "a08", "a09")) values.put(key,
                    knx.state(uid, key));
            return RotaryModel.knx(knx.metadata(uid), values);
        }
        if (route.startsWith("ha:")) return RotaryModel.ha(route.substring(3), ha.states.get(route.substring(3)));
        return new ArrayList<>();
    }

    private String rotaryName(String target) {
        if (CardButtons.target(target)) {
            JSONObject card=CardButtons.find(config, target);
            return card==null?"Virtuelle Beleuchtung · nicht verfügbar":card.optString("name");
        }
        if (target.startsWith("knx:")) {
            String uid=target.substring(4);
            return config.binding(uid).optString("name", knx.title(uid));
        }
        if (target.startsWith("ha:")) {
            String entity=target.substring(3);
            return entityModel(entity).optString("name", HaCommands.attrs(ha.states.get(entity)).optString("friendly_name", entity));
        }
        return "Nicht belegt";
    }

    private String rotaryActionLabel(String action) {
        switch (action) {
            case "auto":
                return "Automatisch";
            case "general":
                return "Allgemeine Belegung";
            case "none":
                return "Nicht belegt";
            case "brightness":
                return "Helligkeit";
            case "white":
                return "Weißton";
            case "position":
                return "Position";
            case "tilt":
                return "Lamellen";
            case "temperature":
                return "Solltemperatur";
            case "volume":
                return "Lautstärke";
            case "percentage":
                return "Geschwindigkeit";
            case "value":
                return "Wert";
            default:
                return "Nicht verfügbar";
        }
    }

    RotaryController.Binding rotaryBinding() {
        RotaryPrefs prefs=rotaryPrefs();
        String focus=rotaryFocus(), target=focus, action=focus.isEmpty()||CardButtons.target(focus)?"general":prefs.focused(focus);
        if (action.equals("general")) {
            target=prefs.generalTarget();
            action=prefs.generalAction();
        }
        if (target.isEmpty()||action.equals("none")) return null;
        List<RotaryModel.Control> controls=rotaryControls(target);
        RotaryModel.Control selected=RotaryModel.select(controls, action);
        return selected==null?null:new RotaryController.Binding(target, rotaryRoute(target), rotaryScreen(), selected);
    }

    /** Detail-header hint; names the target when the knob drives another device than the one shown. */
    String rotaryHintText(RotaryController.Binding knob) {
        String other=knob.target.equals(rotaryFocus())?"":rotaryName(knob.target)+" · ";
        return other+knob.control.label+(knob.control.known()?" ±"+knob.control.display(knob.control.increment):" · Wert unbekannt");
    }

    private String rotarySummary() {
        RotaryController.Binding binding=rotaryBinding();
        return binding==null?"Drehrad · Nicht belegt":rotaryName(binding.target)+" · "+binding.control.label;
    }

    private boolean sendHardwareNumber(RotaryController.Binding binding, double value) {
        if (!isEmulator()&&(rotaryInput==null||!rotaryInput.active())) return false;
        RotaryModel.Control control=binding.control;
        if (!binding.route.equals(rotaryRoute(binding.target))) return false;
        if (binding.route.startsWith("ha:")) {
            String entity=binding.route.substring(3);
            JSONObject payload=data(control.key, control.payload(value));
            if (ha.busy(entity)||!haCan(entity, control.service, payload)) return false;
            haSend(entity, control.service, payload);
        }
        else if (binding.route.startsWith("knx:")) {
            String uid=binding.route.substring(4);
            JSONObject meta=knx.metadata(uid);
            int protection=meta.optString("ofun").equals("19")?31:0;
            try {
                protection=Integer.parseInt(knx.state(uid, "a08"));
            } catch (Exception ignored) {
                Logs.ignored("HardwareScreens.if", ignored);
            }
            String wire=control.wire(value);
            if (!knx.live()||knx.busy(uid)||!Capabilities.allowed(meta, control.key, wire, protection)) return false;
            knx.command(uid, control.key, wire);
        } else return false;
        try {
            writeDiagnostic("rotary-preview.json", new JSONObject().put("target", binding.target).put("route", binding.route)
                    .put("action", control.id).put("value", value).put("scope", binding.scope).put("status", "requested")
                    .put("interaction_test", knx.interactionTest));
        } catch (Exception ignored) {
            Logs.ignored("HardwareScreens.sendHardwareNumber", ignored);
        }
        return true;
    }

    void initRotary() {
        rotary=new RotaryController(new RotaryController.Host() {
            public RotaryController.Binding binding() {
                return rotaryBinding();
            }
            public RotaryPrefs prefs() {
                return rotaryPrefs();
            }
            public boolean allowed() {
                return rotaryAllowed();
            }
            public boolean send(RotaryController.Binding binding, double value) {
                return sendHardwareNumber(binding, value);
            }
            public void feedback(String target, RotaryModel.Control control, double value, String error) {
                if (!error.isEmpty()) message(error);
            }
        });
        initButtons();
        rotaryInput=new RotaryInput(this, new RotaryInput.Listener() {
            public void turn(int count) {
                rotaryTurn(count);
            }
            public void button(Protocol.Frame frame) {
                if (hardwareButtons!=null) hardwareButtons.frame(frame);
            }
            public void stopped() {
                if (rotary!=null) rotary.cancel();
                if (hardwareButtons!=null) hardwareButtons.cancel();
            }
        });
        rotaryInput.lightingPermission(()->rotaryResumed&&!knx.interactionTest&&hardwareOwner!=null&&hardwareOwner.owned());
    }

    private void rotaryTurn(int count) {
        if (rotary==null||!rotaryResumed) return;
        long now=SystemClock.elapsedRealtime();
        if (displayController!=null&&displayController.isBlank()) {
            rotary.cancel();
            rotaryWakeUntil=now+400;
            displayController.wake();
            return;
        }
        if (now<rotaryWakeUntil) {
            rotary.cancel();
            return;
        }
        if (displayController!=null) displayController.activity();
        rotary.input(count);
    }

    void simulateRotary(boolean clockwise) {
        if (!isEmulator()) return;
        Protocol.Frame frame=Protocol.parse(Protocol.frame(1, "octrl", "uid=4.1,ofun=4,"+(clockwise?"a01":"a02")+"="+rotaryPrefs()
                .counts()));
        rotaryTurn(RotaryModel.delta(frame));
    }

    private boolean saveRotary(JSONObject prefs) {
        try {
            savePreferences("rotary", prefs);
            if (rotary!=null) rotary.cancel();
            return true;
        } catch (Exception error) {
            message("Drehrad-Belegung konnte nicht gespeichert werden");
            return false;
        }
    }

    private List<String> rotaryTargets() {
        List<String> targets=new ArrayList<>();
        Iterator<String> ids=config.haEntities().keys();
        while (ids.hasNext()) {
            String target="ha:"+ids.next();
            if (!rotaryControls(target).isEmpty()) targets.add(target);
        }
        for (String uid:visibleKnxIds()) if (mappedOwner(uid).isEmpty()&&!rotaryControls("knx:"+uid).isEmpty()) targets.add("knx:"+uid);
        targets.sort((a, b)->rotaryName(a).compareToIgnoreCase(rotaryName(b)));
        return targets;
    }

    private void configureRotary(String focus) {
        if (CardButtons.target(focus)) {
            configureRotary("");
            return;
        }
        if (rotary!=null) rotary.cancel();
        RotaryPrefs prefs=rotaryPrefs();
        boolean general=focus.isEmpty();
        LinearLayout panel=form();
        panel.addView(text(this, general?"Gilt auf Übersichten und anderen allgemeinen Ansichten.":rotaryName(focus), 17, TEXT));
        gap(panel, 12);
        final String[] selectedTarget={prefs.generalTarget()};
        final TextView target;
        if (general) {
            panel.addView(text(this, "GERÄT", 12, MUTED));
            target=button(this, "", ()->{});
            target.setContentDescription("Drehrad-Gerät auswählen");
            panel.addView(target, new LinearLayout.LayoutParams(-1, -2));
        } else target=null;
        gap(panel, 12);
        panel.addView(text(this, "REGELN", 12, MUTED));
        LinearLayout choices=column(this);
        panel.addView(choices);
        final Spinner[] actionChoice={null};
        final List<String> actions=new ArrayList<>();
        final String[] draftAction={general?prefs.generalAction():prefs.focused(focus)};
        Runnable update=()->{
            if (target!=null) target.setText((selectedTarget[0].isEmpty()?"Gerät suchen oder Belegung entfernen":rotaryName(selectedTarget[0]))+"  ›");
            choices.removeAllViews();
            actions.clear();
            List<String> labels=new ArrayList<>();
            if (!general) {
                actions.add("auto");
                labels.add("Automatisch · passende Gerätefunktion");
                actions.add("general");
                labels.add("Allgemeine Belegung übernehmen");
            }
            actions.add("none");
            labels.add("Nicht belegt");
            String selected=general?selectedTarget[0]:focus;
            for (RotaryModel.Control control:rotaryControls(selected)) {
                actions.add(control.id);
                labels.add(control.label+" · "+control.display(control.increment)+" pro Schritt");
            }
            if (!actions.contains(draftAction[0])&&RotaryPrefs.ACTIONS.contains(draftAction[0])
                    &&(!general||selected.equals(prefs.generalTarget()))) {
                actions.add(draftAction[0]);
                labels.add(rotaryActionLabel(draftAction[0])+" · nicht verfügbar");
            }
            actionChoice[0]=spinner(choices, labels, Math.max(0, actions.indexOf(draftAction[0])));
            actionChoice[0].setContentDescription("Drehrad-Funktion");
        };
        update.run();
        if (target!=null) target.setOnClickListener(v->{
            draftAction[0]=actions.get(actionChoice[0].getSelectedItemPosition());
            List<String> targets=rotaryTargets();
            targets.add(0, "");
            pickHardwareTarget("Drehrad-Gerät auswählen", targets, selectedTarget[0], "Nicht belegt", id->{
                if (!selectedTarget[0].equals(id)) draftAction[0]="none";
                selectedTarget[0]=id;
                update.run();
            });
        });
        gap(panel, 14);
        panel.addView(text(this,
                "Rechts erhöht, links verringert den Wert.", 13, MUTED));
        AlertDialog dialog=settingsDialog(this).setTitle(general?"Drehrad · Allgemein":"Drehrad · Dieses Gerät").setView(scrollForm(panel))
                .setPositiveButton("Speichern", null).setNegativeButton("Abbrechen", null).create();
        panel.addView(button(this, "Tasten & Drehrad einrichten", ()->{
            dialog.dismiss();
            hardwareContext=focus;
            settingsTab="rotary";
            go("settings");
        }));
        showForm(dialog, ()->{
            try {
                JSONObject next=new JSONObject(rotaryPrefs().data.toString());
                String action=actions.get(actionChoice[0].getSelectedItemPosition());
                if (general) {
                    String selected=selectedTarget[0];
                    if (selected.isEmpty()) action="none";
                    next.put("general", new JSONObject().put("target", selected).put("action", action));
                } else {
                    JSONObject devices=next.optJSONObject("devices");
                    if (devices==null) {
                        devices=new JSONObject();
                        next.put("devices", devices);
                    }
                    if (action.equals("auto")) devices.remove(focus);
                    else devices.put(focus, action);
                }
                if (saveRotary(next)) {
                    dialog.dismiss();
                    render();
                }
            } catch (Exception error) {
                message("Drehrad-Belegung konnte nicht gespeichert werden");
            }
        });
    }

    void rotarySettings() {
        RotaryPrefs prefs=rotaryPrefs();
        LinearLayout context=card(this);
        context.addView(heading("devices", "Tasten & Drehrad", "Belegung für den Alltag", CYAN));
        gap(context, 12);
        TextView choose=button(this, (hardwareContext.isEmpty()?"Allgemeine Belegung":rotaryName(hardwareContext))+"  ›", ()->{
            List<String> targets=hardwareTargets();
            targets.add(0, "");
            pickHardwareTarget("Belegung für …", targets, hardwareContext, "Allgemeine Belegung", target->{
                hardwareContext=target;
                render();
            });
        });
        choose.setContentDescription("Tasten-Kontext auswählen");
        context.addView(choose, new LinearLayout.LayoutParams(-1, -2));
        appendPanel(context);
        LinearLayout bindings=column(this);
        content.addView(bindings);
        hardwareBindings(bindings);
        LinearLayout tuning=card(this);
        tuning.addView(heading("knob", "Drehgefühl", "Schrittweite und Impulse anpassen", AMBER));
        gap(tuning, 12);
        tuning.addView(text(this, "IMPULSE PRO SCHRITT", 12, MUTED));
        List<String> countLabels=Arrays.asList("1", "2", "4", "8");
        Spinner counts=spinner(tuning, countLabels, Arrays.asList(1, 2, 4, 8).indexOf(prefs.counts()));
        counts.setContentDescription("Impulse pro Schritt");
        gap(tuning, 8);
        tuning.addView(text(this, "SCHRITTWEITE", 12, MUTED));
        Spinner multiplier=spinner(tuning, Arrays.asList("Normal", "Doppelt", "Fünffach"), Arrays.asList(1, 2, 5)
                .indexOf(prefs.multiplier()));
        multiplier.setContentDescription("Drehrad-Schrittweite");
        CheckBox reverse=new CheckBox(this);
        reverse.setText("Drehrichtung umkehren");
        reverse.setTextSize(18);
        reverse.setMinHeight(dp(this, 56));
        reverse.setChecked(prefs.reverse());
        tuning.addView(reverse);
        tuning.addView(button(this, "Drehgefühl speichern", ()->{
            try {
                JSONObject next=new JSONObject(rotaryPrefs().data.toString());
                next.put("counts_per_step", Arrays.asList(1, 2, 4, 8).get(counts.getSelectedItemPosition()))
                        .put("step_multiplier", Arrays.asList(1, 2, 5).get(multiplier.getSelectedItemPosition()))
                        .put("reverse", reverse.isChecked());
                if (saveRotary(next)) render();
            } catch (Exception ignored) {
                message("Drehrad-Einstellungen konnten nicht gespeichert werden");
            }
        }));
        appendPanel(tuning);
        if (isEmulator()) {
            LinearLayout preview=card(this);
            preview.addView(heading("knob", "Drehrad ausprobieren", "Verwendet die Belegung dieser Ansicht", BLUE));
            gap(preview, 12);
            LinearLayout turns=row(this);
            turns.addView(button(this, "Links drehen", ()->simulateRotary(false)));
            turns.addView(button(this, "Rechts drehen", ()->simulateRotary(true)));
            preview.addView(turns);
            appendPanel(preview);
        } else {
            LinearLayout link=card(this);
            link.addView(text(this, "Erweiterungsmodul · "+rotaryInput.status(), 14, MUTED));
            appendPanel(link);
        }
        lightingSettings();
    }
}
