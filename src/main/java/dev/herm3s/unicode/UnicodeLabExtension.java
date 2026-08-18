package dev.herm3s.unicode;

import burp.api.montoya.BurpExtension;
import burp.api.montoya.MontoyaApi;

public final class UnicodeLabExtension implements BurpExtension {
    @Override
    public void initialize(MontoyaApi api) {
        api.extension().setName("Herm3s");
        api.userInterface().registerHttpRequestEditorProvider(
                context -> new UnicodeRequestEditor(api, context));
        api.logging().logToOutput("Herm3s loaded: Repeater request editor tab registered.");
    }
}
