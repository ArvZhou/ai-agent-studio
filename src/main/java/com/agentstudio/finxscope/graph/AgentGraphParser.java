package com.agentstudio.finxscope.graph;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import com.agentstudio.finxscope.graph.AgentGraphDefinition.AgentDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.BranchDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.EdgeDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.NodeDef;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXParseException;

/**
 * Parses and validates the XML multi-agent graph definition.
 * Uses JDK DOM only; resolves external entities is disabled explicitly.
 */
public final class AgentGraphParser {

    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final String START = "START";
    private static final String END = "END";

    private AgentGraphParser() {
    }

    public static AgentGraphDefinition parse(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return parse(in);
        }
        catch (IOException e) {
            throw new IllegalArgumentException("Cannot read multi-agent graph file " + file + ": " + e.getMessage(), e);
        }
    }

    public static AgentGraphDefinition parse(String xml) {
        return parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    public static AgentGraphDefinition parse(InputStream in) {
        Document document = readDocument(in);
        Element root = document.getDocumentElement();
        if (root == null || !"agent-graph".equals(root.getTagName())) {
            throw new IllegalArgumentException("Root element must be <agent-graph>");
        }
        String graphId = requireId(root.getAttribute("id"), "agent-graph id");
        String graphName = root.getAttribute("name").trim();
        String description = childText(root, "description");

        List<AgentDef> agents = parseAgents(root);
        Element graphElement = childElement(root, "graph");
        if (graphElement == null) {
            throw new IllegalArgumentException("Missing <graph> element");
        }
        List<NodeDef> nodes = parseNodes(graphElement);
        List<EdgeDef> edges = parseEdges(graphElement);
        List<BranchDef> branches = parseBranches(graphElement);

        AgentGraphDefinition definition = new AgentGraphDefinition(
                graphId,
                graphName.isBlank() ? graphId : graphName,
                description,
                List.copyOf(agents),
                List.copyOf(nodes),
                List.copyOf(edges),
                List.copyOf(branches));
        validate(definition);
        return definition;
    }

    private static List<AgentDef> parseAgents(Element root) {
        Element agentsElement = childElement(root, "agents");
        if (agentsElement == null) {
            throw new IllegalArgumentException("Missing <agents> element");
        }
        List<AgentDef> agents = new ArrayList<>();
        for (Element element : children(agentsElement, "agent")) {
            String id = requireId(element.getAttribute("id"), "agent id");
            String name = element.getAttribute("name").trim();
            String description = childText(element, "description");
            String systemPrompt = firstNonBlank(element.getAttribute("system-prompt"),
                    childText(element, "system-prompt"));
            if (systemPrompt.isBlank()) {
                throw new IllegalArgumentException("Agent '" + id + "' must define a <system-prompt>");
            }
            List<String> tools = new ArrayList<>();
            Element toolsElement = childElement(element, "tools");
            if (toolsElement != null) {
                for (Element tool : children(toolsElement, "tool")) {
                    String toolName = tool.getTextContent().trim();
                    if (!toolName.isEmpty()) {
                        tools.add(toolName);
                    }
                }
            }
            String toolsAttribute = element.getAttribute("tools");
            if (!toolsAttribute.isBlank()) {
                for (String part : toolsAttribute.split(",")) {
                    String toolName = part.trim();
                    if (!toolName.isEmpty()) {
                        tools.add(toolName);
                    }
                }
            }
            int maxModelCalls = intAttribute(element, "max-model-calls", 6);
            if (maxModelCalls < 1) {
                throw new IllegalArgumentException("Agent '" + id + "' max-model-calls must be >= 1");
            }
            agents.add(new AgentDef(id, name.isBlank() ? id : name, description, systemPrompt,
                    List.copyOf(tools), maxModelCalls));
        }
        if (agents.isEmpty()) {
            throw new IllegalArgumentException("<agents> must contain at least one <agent>");
        }
        return agents;
    }

    private static List<NodeDef> parseNodes(Element graphElement) {
        List<NodeDef> nodes = new ArrayList<>();
        for (Element element : children(graphElement, "node")) {
            String id = requireId(element.getAttribute("id"), "node id");
            String agent = requireId(element.getAttribute("agent"), "node agent");
            String outputKey = element.getAttribute("output").trim();
            if (outputKey.isBlank()) {
                outputKey = id;
            }
            if ("input".equals(outputKey)) {
                throw new IllegalArgumentException("Node '" + id + "' output must not be 'input'");
            }
            String inputAttribute = element.getAttribute("input").trim();
            List<String> inputs = new ArrayList<>();
            if (inputAttribute.isEmpty()) {
                inputs.add("input");
            }
            else {
                for (String part : inputAttribute.split(",")) {
                    String key = part.trim();
                    if (!key.isEmpty()) {
                        inputs.add(key);
                    }
                }
            }
            nodes.add(new NodeDef(id, agent, List.copyOf(inputs), outputKey));
        }
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("<graph> must contain at least one <node>");
        }
        return nodes;
    }

    private static List<EdgeDef> parseEdges(Element graphElement) {
        List<EdgeDef> edges = new ArrayList<>();
        for (Element element : children(graphElement, "edge")) {
            String from = requiredAttribute(element, "from", "edge");
            String to = requiredAttribute(element, "to", "edge");
            edges.add(new EdgeDef(from, to));
        }
        return edges;
    }

    private static List<BranchDef> parseBranches(Element graphElement) {
        List<BranchDef> branches = new ArrayList<>();
        for (Element element : children(graphElement, "branch")) {
            String from = requiredAttribute(element, "from", "branch");
            String condition = requiredAttribute(element, "condition", "branch");
            String to = requiredAttribute(element, "to", "branch");
            String otherwise = element.getAttribute("otherwise").trim();
            if (otherwise.isEmpty()) {
                otherwise = END;
            }
            branches.add(new BranchDef(from, condition, to, otherwise));
        }
        return branches;
    }

    private static void validate(AgentGraphDefinition definition) {
        Map<String, AgentDef> agents = new LinkedHashMap<>();
        for (AgentDef agent : definition.agents()) {
            if (agents.put(agent.id(), agent) != null) {
                throw new IllegalArgumentException("Duplicate agent id: " + agent.id());
            }
        }
        Map<String, NodeDef> nodes = new LinkedHashMap<>();
        Set<String> outputKeys = new HashSet<>();
        for (NodeDef node : definition.nodes()) {
            if (nodes.put(node.id(), node) != null) {
                throw new IllegalArgumentException("Duplicate node id: " + node.id());
            }
            if (!agents.containsKey(node.agent())) {
                throw new IllegalArgumentException("Node '" + node.id() + "' references unknown agent '"
                        + node.agent() + "'");
            }
            if (!outputKeys.add(node.outputKey())) {
                throw new IllegalArgumentException("Duplicate node output key: " + node.outputKey());
            }
        }
        for (NodeDef node : definition.nodes()) {
            for (String input : node.inputs()) {
                if (!"input".equals(input) && !outputKeys.contains(input)) {
                    throw new IllegalArgumentException("Node '" + node.id() + "' references unknown input '"
                            + input + "'");
                }
            }
        }
        if (definition.edges().isEmpty() && definition.branches().isEmpty()) {
            throw new IllegalArgumentException("Graph must define at least one <edge> or <branch>");
        }
        for (EdgeDef edge : definition.edges()) {
            if (END.equals(edge.from()) || START.equals(edge.to())) {
                throw new IllegalArgumentException("Invalid edge: " + edge.from() + " -> " + edge.to());
            }
            requireGraphRef(edge.from(), nodes, true, "edge from");
            requireGraphRef(edge.to(), nodes, false, "edge to");
        }
        Set<String> branchSources = new HashSet<>();
        for (BranchDef branch : definition.branches()) {
            if (!branchSources.add(branch.from())) {
                throw new IllegalArgumentException("Only one <branch> per source node is supported: "
                        + branch.from());
            }
            if (!nodes.containsKey(branch.from())) {
                throw new IllegalArgumentException("Branch source must be a node: " + branch.from());
            }
            ConditionEvaluator.validate(branch.condition());
            requireGraphRef(branch.to(), nodes, false, "branch to");
            requireGraphRef(branch.otherwise(), nodes, false, "branch otherwise");
        }
    }

    private static void requireGraphRef(String ref, Map<String, NodeDef> nodes, boolean allowStart, String label) {
        if (nodes.containsKey(ref)) {
            return;
        }
        if (allowStart && START.equals(ref)) {
            return;
        }
        if (END.equals(ref)) {
            return;
        }
        throw new IllegalArgumentException("Unknown " + label + " reference: " + ref);
    }

    private static Document readDocument(InputStream in) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException exception) {
                    // ignore warnings
                }

                @Override
                public void error(SAXParseException exception) {
                    throw new IllegalArgumentException("Invalid XML: " + exception.getMessage(), exception);
                }

                @Override
                public void fatalError(SAXParseException exception) {
                    throw new IllegalArgumentException("Invalid XML: " + exception.getMessage(), exception);
                }
            });
            return builder.parse(in);
        }
        catch (IllegalArgumentException e) {
            throw e;
        }
        catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse multi-agent graph XML: " + e.getMessage(), e);
        }
    }

    private static String requireId(String value, String label) {
        String trimmed = value == null ? "" : value.trim();
        if (!ID_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Invalid " + label + ": '" + trimmed
                    + "' (allowed: letters, digits, '_' and '-')");
        }
        return trimmed;
    }

    private static String requiredAttribute(Element element, String name, String context) {
        String value = element.getAttribute(name).trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("<" + context + "> requires attribute '" + name + "'");
        }
        return value;
    }

    private static int intAttribute(Element element, String name, int fallback) {
        String value = element.getAttribute(name).trim();
        if (value.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        }
        catch (NumberFormatException e) {
            throw new IllegalArgumentException("Attribute '" + name + "' must be an integer: " + value);
        }
    }

    private static Element childElement(Element parent, String tag) {
        NodeList list = parent.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            if (list.item(i) instanceof Element element && tag.equals(element.getTagName())) {
                return element;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> result = new ArrayList<>();
        NodeList list = parent.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            if (list.item(i) instanceof Element element && tag.equals(element.getTagName())) {
                result.add(element);
            }
        }
        return result;
    }

    private static String childText(Element parent, String tag) {
        Element child = childElement(parent, tag);
        return child == null ? "" : child.getTextContent().trim();
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first.trim();
        }
        return second == null ? "" : second.trim();
    }
}
