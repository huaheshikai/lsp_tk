package com.eigenlux.roamer;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;

/**
 * Verifies key and placeholder parity between default and values-zh string tables.
 */
public class StringsParityTest {
    private static final Pattern PLACEHOLDER = Pattern.compile("%\\d+\\$[a-zA-Z]");

    private static File resFile(String rel) {
        File direct = new File(rel);
        if (direct.exists()) return direct;
        File nested = new File("app/" + rel);
        if (nested.exists()) return nested;
        throw new IllegalStateException("resource not found: " + rel);
    }

    private static Map<String, String> parseStrings(String rel) throws Exception {
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(resFile(rel));
        NodeList nodes = doc.getElementsByTagName("string");
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node el = nodes.item(i);
            Node nameAttr = el.getAttributes().getNamedItem("name");
            if (nameAttr != null) {
                map.put(nameAttr.getNodeValue(), el.getTextContent());
            }
        }
        return map;
    }

    private static List<String> placeholders(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) out.add(m.group());
        Collections.sort(out);
        return out;
    }

    @Test
    public void bothLocalesDefineSameKeysAndPlaceholders() throws Exception {
        Map<String, String> def = parseStrings("src/main/res/values/strings.xml");
        Map<String, String> zh = parseStrings("src/main/res/values-zh/strings.xml");
        assertEquals(def.keySet(), zh.keySet());
        for (Map.Entry<String, String> e : def.entrySet()) {
            assertEquals(e.getKey(), placeholders(e.getValue()), placeholders(zh.get(e.getKey())));
        }
    }
}
