/*
 * Copyright (c) 2010-2026 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.core.tool.standard.internal;

import static org.openhab.core.semantics.SemanticTags.METADATA_NAMESPACE;
import static org.openhab.core.semantics.SemanticTags.REL_HAS_LOCATION;
import static org.openhab.core.semantics.SemanticTags.REL_IS_PART_OF;
import static org.openhab.core.semantics.SemanticTags.REL_IS_POINT_OF;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.GroupItem;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.items.ItemUtil;
import org.openhab.core.items.Metadata;
import org.openhab.core.items.MetadataKey;
import org.openhab.core.items.MetadataRegistry;
import org.openhab.core.library.CoreItemFactory;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.library.types.UpDownType;
import org.openhab.core.semantics.Equipment;
import org.openhab.core.semantics.SemanticTags;
import org.openhab.core.semantics.Tag;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.types.State;
import org.openhab.core.voice.security.ItemPermission;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link FindItemsTool} is a {@link Tool} that searches the accessible items by name, label, synonyms, tag and the
 * labels of their locations, equipment and groups. The results can be filtered, e.g. to find all lights that are on.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class FindItemsTool implements Tool {
    public static final String ID = "item-find";

    static final int DEFAULT_LIMIT = 10;
    static final int MAX_LIMIT = 50;
    private static final int MAX_PARENT_DEPTH = 5;
    private static final int MAX_CONTEXT_LABELS = 3;
    private static final int MIN_TYPO_LENGTH = 5;
    private static final int LONG_TERM_LENGTH = 9;

    private static final String SYNONYMS_NAMESPACE = "synonyms";
    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern COMPARISON = Pattern.compile("(<=|>=|<|>)\\s*(-?\\d+(?:\\.\\d+)?)\\s*%?");
    private static final List<String> TYPES = List.of(CoreItemFactory.CALL, CoreItemFactory.COLOR,
            CoreItemFactory.CONTACT, CoreItemFactory.DATETIME, CoreItemFactory.DIMMER, GroupItem.TYPE,
            CoreItemFactory.IMAGE, CoreItemFactory.LOCATION, CoreItemFactory.NUMBER, CoreItemFactory.PLAYER,
            CoreItemFactory.ROLLERSHUTTER, CoreItemFactory.STRING, CoreItemFactory.SWITCH);

    private final ItemRegistry itemRegistry;
    private final ItemPermissionResolver itemPermissionResolver;
    private final MetadataRegistry metadataRegistry;
    private final TimeZoneProvider timeZoneProvider;

    /**
     * An item with the texts to search.
     *
     * @param parents the accessible semantic parents and groups, closest first
     * @param own the name, label and synonyms of the item
     * @param other the tags of the item, and the labels and synonyms of its parents
     */
    private record Candidate(Item item, List<Item> parents, String own, String other) {
    }

    private record Match(Candidate candidate, int matchedTerms, int score) {
    }

    @Activate
    public FindItemsTool(final @Reference ItemRegistry itemRegistry,
            final @Reference ItemPermissionResolver itemPermissionResolver,
            final @Reference MetadataRegistry metadataRegistry, final @Reference TimeZoneProvider timeZoneProvider) {
        this.itemRegistry = itemRegistry;
        this.itemPermissionResolver = itemPermissionResolver;
        this.metadataRegistry = metadataRegistry;
        this.timeZoneProvider = timeZoneProvider;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "Find Items";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return """
                Searches the accessible Items and returns their name, type, context and current state.
                Use it to find a device that is not listed in the system prompt, or to answer questions about several \
                Items, e.g. tag 'Light' with state 'ON' for the lights that are on, tag 'Window' with state 'OPEN' for \
                open windows, or tag 'Battery' with state '<20' for low batteries.
                Needs a query or at least one filter. An Item must match all filters.""";
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.ITEMS;
    }

    @Override
    public ToolEffect getEffect() {
        return ToolEffect.READ;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of(
                new ToolInput("query", ToolInputType.STRING,
                        "Words describing the Item, e.g. 'garage door' or 'office temperature'", false),
                ToolInput.choice("type", "Only Items of this type", TYPES, false),
                new ToolInput("tag", ToolInputType.STRING,
                        "Only Items with this tag or semantic type, or that belong to equipment of this type, "
                                + "e.g. Light, Window or Temperature",
                        false),
                new ToolInput("location", ToolInputType.STRING,
                        "Only Items in the location with this Item name or label, e.g. Kitchen", false),
                new ToolInput("state", ToolInputType.STRING,
                        "Only Items with this state, e.g. ON or OPEN, or a comparison with a number, e.g. <20 or >=25.5",
                        false),
                new ToolInput("limit", ToolInputType.INTEGER,
                        "Maximum number of results, default " + DEFAULT_LIMIT + ", maximum " + MAX_LIMIT, false));
    }

    @Override
    public String call(Map<String, Object> params, ToolContext toolContext) throws ToolException {
        @Nullable
        Locale locale = toolContext.locale();
        ToolCaller caller = toolContext.caller();
        String query = text(params, "query");
        String type = text(params, "type");
        String tag = text(params, "tag");
        String location = text(params, "location");
        String state = text(params, "state");
        List<String> terms = words(query);
        boolean filtered = !(type.isEmpty() && tag.isEmpty() && location.isEmpty() && state.isEmpty());
        if (terms.isEmpty() && (!filtered || !query.isEmpty())) {
            throw new ToolException("A 'query' with words to search for, or at least one filter is required");
        }
        if ((state.startsWith("<") || state.startsWith(">")) && !COMPARISON.matcher(state).matches()) {
            throw new ToolException("Cannot compare with '" + state + "', use a number without a unit, e.g. <20");
        }
        int limit = DEFAULT_LIMIT;
        if (params.get("limit") instanceof Number n) {
            limit = Math.max(1, Math.min(MAX_LIMIT, n.intValue()));
        }

        List<Candidate> candidates = new ArrayList<>();
        for (Item item : itemRegistry.getItems()) {
            if (!itemPermissionResolver.isAccessible(item, caller) || !matchesType(item, type)
                    || !matchesState(item, state, type)) {
                continue;
            }
            List<Item> parents = parents(item, caller);
            if (matchesTag(item, parents, tag) && matchesLocation(parents, location)) {
                candidates.add(candidate(item, parents));
            }
        }
        List<Match> matches = match(candidates, terms);
        if (matches.isEmpty()) {
            return "No Items found" + (query.isEmpty() ? "" : " matching '" + query + "'")
                    + (filtered ? " with the given filters." : ".");
        }

        matches.sort(Comparator.comparingInt(Match::matchedTerms).reversed()
                .thenComparing(Comparator.comparingInt(Match::score).reversed())
                .thenComparing(m -> m.candidate().item().getName()));

        StringBuilder result = new StringBuilder();
        for (Match match : matches.subList(0, Math.min(limit, matches.size()))) {
            Item item = match.candidate().item();
            result.append("- ").append(item.getName()).append(" (").append(item.getType());
            if (itemPermissionResolver.getPermission(item, caller) == ItemPermission.READ_ONLY) {
                result.append(", read-only");
            }
            result.append(")");
            String label = item.getLabel();
            if (label != null && !label.isBlank()) {
                result.append(" \"").append(label).append("\"");
            }
            List<Item> parents = match.candidate().parents();
            if (!parents.isEmpty()) {
                result.append(" in ").append(String.join(", ",
                        parents.stream().limit(MAX_CONTEXT_LABELS).map(FindItemsTool::labelOrName).toList()));
            }
            result.append(": ").append(ToolUtil.formatItemState(item, locale, timeZoneProvider.getTimeZone()))
                    .append("\n");
        }
        if (matches.size() > limit) {
            result.append("(").append(matches.size() - limit).append(" more, refine the search to narrow down)\n");
        }
        return result.toString().trim();
    }

    private static String text(Map<String, Object> params, String name) {
        return params.get(name) instanceof String s ? s.trim() : "";
    }

    private static boolean matchesType(Item item, String type) {
        return type.isEmpty() || type.equalsIgnoreCase(ItemUtil.getMainItemType(item.getType()));
    }

    private static boolean matchesState(Item item, String expected, String type) {
        if (expected.isEmpty()) {
            return true;
        }
        if (item instanceof GroupItem && !GroupItem.TYPE.equalsIgnoreCase(type)) {
            // the members are found themselves
            return false;
        }
        State state = item.getState();
        Matcher comparison = COMPARISON.matcher(expected);
        if (comparison.matches()) {
            BigDecimal number = number(state);
            if (number == null) {
                return false;
            }
            int result = number.compareTo(new BigDecimal(comparison.group(2)));
            return switch (comparison.group(1)) {
                case "<" -> result < 0;
                case "<=" -> result <= 0;
                case ">" -> result > 0;
                default -> result >= 0;
            };
        }
        return isState(state, expected) || isState(item.getStateAs(OnOffType.class), expected)
                || isState(item.getStateAs(UpDownType.class), expected) || isNumber(number(state), expected);
    }

    private static boolean isState(@Nullable State state, String expected) {
        return state != null && expected.equalsIgnoreCase(state.toString());
    }

    private static boolean isNumber(@Nullable BigDecimal number, String expected) {
        try {
            return number != null && number.compareTo(new BigDecimal(expected.replace("%", "").trim())) == 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static @Nullable BigDecimal number(State state) {
        if (state instanceof QuantityType<?> quantity) {
            return quantity.toBigDecimal();
        }
        return state instanceof DecimalType decimal ? decimal.toBigDecimal() : null;
    }

    private static boolean matchesTag(Item item, List<Item> parents, String tag) {
        if (tag.isEmpty()) {
            return true;
        }
        Class<? extends Tag> semanticTag = SemanticTags.getById(tag);
        if (semanticTag == null) {
            semanticTag = SemanticTags.getById(tag.substring(0, 1).toUpperCase(Locale.ROOT) + tag.substring(1));
        }
        if (hasTag(item, tag, semanticTag)) {
            return true;
        }
        for (Item parent : parents) {
            if (SemanticTags.getSemanticType(parent) instanceof Class<?> parentType
                    && Equipment.class.isAssignableFrom(parentType) && hasTag(parent, tag, semanticTag)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTag(Item item, String tag, @Nullable Class<? extends Tag> semanticTag) {
        for (String itemTag : item.getTags()) {
            if (itemTag.equalsIgnoreCase(tag)) {
                return true;
            }
            Class<? extends Tag> itemSemanticTag = SemanticTags.getById(itemTag);
            if (semanticTag != null && itemSemanticTag != null && semanticTag.isAssignableFrom(itemSemanticTag)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesLocation(List<Item> parents, String location) {
        return location.isEmpty() || parents.stream().anyMatch(
                parent -> location.equalsIgnoreCase(parent.getName()) || location.equalsIgnoreCase(parent.getLabel()));
    }

    private Candidate candidate(Item item, List<Item> parents) {
        List<String> own = new ArrayList<>(List.of(item.getName(), labelOrName(item)));
        own.add(synonyms(item));
        List<String> other = new ArrayList<>(item.getTags());
        for (Item parent : parents) {
            other.add(labelOrName(parent));
            other.add(synonyms(parent));
        }
        return new Candidate(item, parents, String.join(" ", own).toLowerCase(Locale.ROOT),
                String.join(" ", other).toLowerCase(Locale.ROOT));
    }

    private String synonyms(Item item) {
        Metadata synonyms = metadataRegistry.get(new MetadataKey(SYNONYMS_NAMESPACE, item.getName()));
        return synonyms == null ? "" : synonyms.getValue();
    }

    private static List<Match> match(List<Candidate> candidates, List<String> terms) {
        // A term may only be a typo if no item contains it, so that "light" does not also find "night".
        Set<String> typos = new HashSet<>();
        for (String term : terms) {
            if (term.length() >= MIN_TYPO_LENGTH
                    && candidates.stream().noneMatch(c -> c.own().contains(term) || c.other().contains(term))) {
                typos.add(term);
            }
        }
        List<Match> matches = new ArrayList<>();
        for (Candidate candidate : candidates) {
            int matchedTerms = 0;
            int score = 0;
            for (String term : terms) {
                boolean typo = typos.contains(term);
                if (typo ? containsSimilar(candidate.own(), term) : candidate.own().contains(term)) {
                    matchedTerms++;
                    score += 2;
                } else if (typo ? containsSimilar(candidate.other(), term) : candidate.other().contains(term)) {
                    matchedTerms++;
                    score++;
                }
            }
            if (matchedTerms > 0 || terms.isEmpty()) {
                matches.add(new Match(candidate, matchedTerms, score));
            }
        }
        return matches;
    }

    private static boolean containsSimilar(String text, String term) {
        int maxDistance = term.length() >= LONG_TERM_LENGTH ? 2 : 1;
        return words(text).stream().anyMatch(word -> isSimilar(word, term, maxDistance));
    }

    /**
     * Returns whether one word can be turned into the other by adding, removing or replacing a few letters, or swapping
     * neighbors.
     */
    private static boolean isSimilar(String a, String b, int maxDistance) {
        if (Math.abs(a.length() - b.length()) > maxDistance) {
            return false;
        }
        int[][] distance = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            for (int j = 0; j <= b.length(); j++) {
                if (i == 0 || j == 0) {
                    distance[i][j] = i + j;
                    continue;
                }
                int replace = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int best = Math.min(Math.min(distance[i - 1][j], distance[i][j - 1]) + 1,
                        distance[i - 1][j - 1] + replace);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    best = Math.min(best, distance[i - 2][j - 2] + 1);
                }
                distance[i][j] = best;
            }
        }
        return distance[a.length()][b.length()] <= maxDistance;
    }

    /**
     * Collects the item's accessible semantic parents and groups, closest first.
     */
    private List<Item> parents(Item item, ToolCaller caller) {
        Set<String> visited = new LinkedHashSet<>();
        visited.add(item.getName());
        List<Item> parents = new ArrayList<>();
        List<Item> currentLayer = List.of(item);
        for (int depth = 0; depth < MAX_PARENT_DEPTH && !currentLayer.isEmpty(); depth++) {
            List<Item> nextLayer = new ArrayList<>();
            for (Item child : currentLayer) {
                for (String parentName : parentNames(child)) {
                    if (!visited.add(parentName)) {
                        continue;
                    }
                    Item parent = itemRegistry.get(parentName);
                    if (parent != null && itemPermissionResolver.isAccessible(parent, caller)) {
                        nextLayer.add(parent);
                    }
                }
            }
            parents.addAll(nextLayer);
            currentLayer = nextLayer;
        }
        return parents;
    }

    private static String labelOrName(Item item) {
        String label = item.getLabel();
        return label != null && !label.isBlank() ? label : item.getName();
    }

    private Set<String> parentNames(Item item) {
        Set<String> names = new LinkedHashSet<>();
        Metadata semantics = metadataRegistry.get(new MetadataKey(METADATA_NAMESPACE, item.getName()));
        if (semantics != null) {
            for (String relation : List.of(REL_IS_POINT_OF, REL_IS_PART_OF, REL_HAS_LOCATION)) {
                if (semantics.getConfiguration().get(relation) instanceof String parent && !parent.isBlank()) {
                    names.add(parent);
                }
            }
        }
        names.addAll(item.getGroupNames());
        return names;
    }

    private static List<String> words(String text) {
        return NOT_A_WORD.splitAsStream(text.toLowerCase(Locale.ROOT)).filter(word -> !word.isEmpty()).distinct()
                .toList();
    }
}
