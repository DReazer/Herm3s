package dev.herm3s.unicode;

import burp.api.montoya.BurpExtension;
import burp.api.montoya.MontoyaApi;

public final class UnicodeLabExtension implements BurpExtension {
    @Override
    public void initialize(MontoyaApi api) {
        api.extension().setName("Unicode Lab");
        api.userInterface().registerHttpRequestEditorProvider(
                context -> new UnicodeRequestEditor(api, context));
        api.logging().logToOutput("Unicode Lab loaded: Repeater request editor tab registered.");
    }
}
