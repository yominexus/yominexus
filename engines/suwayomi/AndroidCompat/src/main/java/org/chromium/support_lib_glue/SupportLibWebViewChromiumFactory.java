// Copyright 2018 The Chromium Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package org.chromium.support_lib_glue;

import android.content.Context;
import android.net.Uri;
import android.webkit.ValueCallback;
import android.webkit.WebView;

import androidx.annotation.GuardedBy;
import androidx.annotation.IntDef;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.chromium.support_lib_boundary.WebViewProviderFactoryBoundaryInterface;
import org.chromium.support_lib_boundary.util.BoundaryInterfaceReflectionUtil;
import org.chromium.support_lib_boundary.util.Features;
import xyz.nulldev.androidcompat.webkit.DocumentStartScriptProvider;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Support library glue version of WebViewChromiumFactoryProvider. */
public class SupportLibWebViewChromiumFactory implements WebViewProviderFactoryBoundaryInterface {
    // SupportLibWebkitToCompatConverterAdapter
    private final InvocationHandler mCompatConverterAdapter;
    private static final String[] sWebViewSupportedFeatures =
            new String[] {
                Features.USER_AGENT_METADATA,
                Features.COOKIE_INTERCEPT,
                Features.JS_INJECTION_IN_FRAME_AND_WORLD,
                Features.DOCUMENT_START_SCRIPT,
                Features.WEB_MESSAGE_LISTENER,
                Features.WEB_MESSAGE_ARRAY_BUFFER,
                Features.MULTI_PROFILE,
                Features.CUSTOM_REQUEST_HEADERS,
            };

    public SupportLibWebViewChromiumFactory() {
        mCompatConverterAdapter =
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new SupportLibWebkitToCompatConverterAdapter());
    }

    @Override
    public /* WebViewBuilderBoundaryInterface */ InvocationHandler getWebViewBuilder() {
        throw new RuntimeException("Not supported");
    }

    @Override
    public /* WebContentBoundaryInterface */ InvocationHandler buildWebContent(
            Consumer<BiConsumer<Integer, Object>> buildConfig) {
        throw new RuntimeException("Not supported");
    }

    @Override
    public /* WebViewProvider */ InvocationHandler createWebView(WebView webView) {
        // YN -->
        InvocationHandler chromiumHandler = BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                new SupportLibWebViewChromium(webView));
        return (proxy, method, args) -> {
            if (method.getName().equals("addDocumentStartJavaScript")
                    && webView.getWebViewProvider() instanceof DocumentStartScriptProvider) {
                return ((DocumentStartScriptProvider) webView.getWebViewProvider())
                        .addDocumentStartJavaScript((String) args[0], (String[]) args[1]);
            }
            return chromiumHandler.invoke(proxy, method, args);
        };
        // YN <--
    }

    @Override
    public InvocationHandler getWebkitToCompatConverter() {
        return mCompatConverterAdapter;
    }

    @Override
    public InvocationHandler getStatics() {
        throw new RuntimeException("Not supported");
    }

    @VisibleForTesting
    public static String[] assembleSupportedFeatures() {
        throw new RuntimeException("Not supported");
    }

    @Override
    public String[] getSupportedFeatures() {
        // YN -->
        return WebView.isDocumentStartScriptSupported()
                ? new String[] {"USER_AGENT_METADATA", "DOCUMENT_START_SCRIPT:1"}
                : sWebViewSupportedFeatures;
        // YN <--
    }

    @Override
    public InvocationHandler getServiceWorkerController() {
        throw new RuntimeException("Not supported");
    }

    @Override
    public InvocationHandler getTracingController() {
        throw new RuntimeException("Not supported");
    }

    @Override
    public InvocationHandler getProxyController() {
        throw new RuntimeException("Not supported");
    }

    @Override
    public InvocationHandler getDropDataProvider() {
        throw new RuntimeException("Not supported");
    }

    @Override
    public InvocationHandler getProfileStore() {
        throw new RuntimeException("Not supported");
    }

    @Override
    public void startUpWebView(
            Consumer<BiConsumer<Integer, Object>> config,
            Consumer<Consumer<BiConsumer<Integer, Object>>> onSuccess,
            Consumer<Consumer<BiConsumer<Integer, Object>>> onFailure) {
        throw new RuntimeException("Not supported");
    }

    @Override
    public void startUpWebView(
            /* WebViewStartUpConfig */ InvocationHandler configInvoHandler,
            /* WebViewStartUpCallback */ InvocationHandler callbackInvoHandler) {
        throw new RuntimeException("Not supported");
    }
}
