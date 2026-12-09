/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.visitor

import spock.lang.Specification

import javax.tools.Diagnostic

/**
 * A fixed-seed sample of random contract hierarchies (interfaces that extend each other, a bean class or an {@code @Introduction}
 * interface at the bottom, {@code @Secured} on contract methods, on the bean's own methods, on private and static methods) that is
 * compiled in memory and checked against an oracle that states the documented guard rules independently of the processor:
 * <ul>
 * <li>I1: a method that a reachable contract guards is never left unguarded, and never gets another guard, in the bean;
 * <li>I2: different guards of the nearest contracts of one method, with no guard of its own, are the conflict error, in any
 * declaration order (the order of the hierarchies is random, and the oracle does not depend on it);
 * <li>I3: the same guard from two paths is applied once, with no role twice;
 * <li>I4: a private or static contract method never gives a guard and never causes an error;
 * <li>I5: the result does not depend on the order of the {@code extends}/{@code implements} lists or of the members: the oracle
 * has no order, and every hierarchy is rendered in a random order.
 * </ul>
 * The hierarchies without a conflict are compiled together, with one read of all their beans; the ones with a conflict, which fail
 * the compilation by design, are compiled together in a second run. The known gap (a guarded {@code default} method that an
 * {@code @Introduction} interface inherits without redeclaring it has no executable method to carry the guard) is not checked.
 */
class ContractGuardsPropertySpec extends Specification {

    static final long SEED = 7
    static final int CASES = 50

    static final String SEC = '@io.micronaut.security.annotation.Secured'
    static final String ROOT = '@jakarta.inject.Singleton @io.micronaut.graphql.tools.annotation.GraphQLRootResolver'
    static final String SECURED = 'package io.micronaut.security.annotation; import java.lang.annotation.*; ' +
            '@Retention(RetentionPolicy.RUNTIME) public @interface Secured { String[] value(); }'
    static final String ANSWERING = 'package res; import java.lang.annotation.*; ' +
            '@io.micronaut.aop.Introduction @Retention(RetentionPolicy.RUNTIME) public @interface Answering { }'
    static final Map<String, String> HEAD = [f: 'String f()', g: 'String g(int x)']
    static final Map<String, String> KEY = [f: 'f()', g: 'g(int)', p: 'p()', s: 's()']

    Random rnd

    // ------------------------------------------------------------------ generation

    private List<String> randGuard() {
        int r = rnd.nextInt(100)
        r < 30 ? null : r < 55 ? ['ADMIN'] : r < 80 ? ['USER'] : r < 90 ? ['ADMIN', 'USER'] : ['USER', 'ADMIN']
    }

    private boolean chance(int percent) {
        rnd.nextInt(100) < percent
    }

    private static Set<String> ancestors(Map cs, String name) {
        Set<String> out = new LinkedHashSet<>()
        List<String> work = new ArrayList<>(cs[name].parents as List<String>)
        while (work) {
            String n = work.remove(0)
            if (out.add(n)) {
                work.addAll(cs[n].parents as List<String>)
            }
        }
        out
    }

    private static Set<String> closure(Map cs, Collection<String> direct) {
        Set<String> out = new LinkedHashSet<>(direct)
        direct.each { out.addAll(ancestors(cs, it)) }
        out
    }

    /** the most specific declarers of a signature among the contracts reachable from start */
    private static List<String> mostSpecific(Map cs, Collection<String> start, String sig) {
        def declarers = closure(cs, start).findAll { cs[it].decls[sig] != null }
        declarers.findAll { d -> !declarers.any { o -> o != d && ancestors(cs, o).contains(d) } }.toList()
    }

    private Map genCase(int id) {
        Map cs = [:]
        int nc = 1 + rnd.nextInt(6)
        for (int i = 0; i < nc; i++) {
            List<String> pool = (0..<i).collect { "C${it}".toString() }
            Collections.shuffle(pool, rnd)
            int np = i == 0 ? 0 : Math.min(i, rnd.nextInt(100) < 35 ? 0 : (rnd.nextInt(100) < 70 ? 1 : 2))
            Map c = [name: "C${i}".toString(), parents: pool.take(np), decls: [:], priv: null, stat: null]
            cs[c.name] = c
            HEAD.keySet().each { sig ->
                if (chance(55)) {
                    c.decls[sig] = [kind: chance(12) ? 'default' : 'abstract', guard: randGuard()]
                }
            }
            if (chance(18)) {
                c.priv = chance(50) ? 'PRIV1' : 'PRIV2'
            }
            if (chance(18)) {
                c.stat = chance(50) ? 'STAT1' : 'STAT2'
            }
            // javac: several unrelated declarations, one of them a default, must be redeclared
            HEAD.keySet().each { sig ->
                if (c.decls[sig] == null) {
                    def ms = mostSpecific(cs, c.parents as List<String>, sig)
                    if (ms.size() > 1 && ms.any { cs[it].decls[sig].kind == 'default' }) {
                        c.decls[sig] = [kind: 'abstract', guard: randGuard()]
                    }
                }
            }
        }
        Map t = [kind: chance(55) ? 'intro' : 'class']
        List<String> names = cs.keySet().toList()
        Collections.shuffle(names, rnd)
        int r = rnd.nextInt(100)
        int k = Math.min(names.size(), r < 8 ? 0 : r < 38 ? 1 : r < 73 ? 2 : 3)
        t.direct = names.take(k)
        t.hasBase = false
        t.baseIfaces = []
        if (t.kind == 'class' && chance(40)) {
            List<String> rest = names.drop(k)
            t.baseIfaces = rest.take(Math.min(rest.size(), 1 + rnd.nextInt(2)))
            t.hasBase = !(t.baseIfaces as List).isEmpty()
        }
        Set<String> all = closure(cs, (t.direct as List<String>) + (t.baseIfaces as List<String>))
        t.reach = all
        t.own = [:]       // sig -> own guard (null = declared without a guard); present = the bean declares the sig itself
        t.probeP = false
        t.probeS = false
        HEAD.keySet().each { sig ->
            def declarers = all.findAll { cs[it].decls[sig] != null }
            if (declarers.isEmpty()) {
                return
            }
            if (t.kind == 'intro') {
                def ms = mostSpecific(cs, t.direct as List<String>, sig)
                boolean must = ms.size() > 1 && ms.any { cs[it].decls[sig].kind == 'default' }
                if (must || chance(40)) {
                    t.own[sig] = [guard: chance(25) ? randGuard() : null]
                }
            } else {
                boolean inBase = closure(cs, t.baseIfaces as List<String>).any { cs[it].decls[sig] != null }
                if (t.hasBase && inBase) {
                    if (chance(35)) {
                        t.own[sig] = [guard: chance(12) ? randGuard() : null]
                    }
                } else {
                    def ms = mostSpecific(cs, (t.direct as List<String>) + (t.baseIfaces as List<String>), sig)
                    boolean skip = ms.size() == 1 && cs[ms[0]].decls[sig].kind == 'default' && chance(40)
                    if (!skip) {
                        t.own[sig] = [guard: chance(12) ? randGuard() : null]
                    }
                }
            }
        }
        if (all.any { cs[it].priv != null } && chance(60)) {
            t.probeP = true
        }
        if (all.any { cs[it].stat != null } && chance(60)) {
            t.probeS = true
        }
        Map c = [id: id, cs: cs, t: t, seed: rnd.nextLong()]
        c.oracle = oracle(c)
        c.features = features(c)
        c
    }

    /** sig -> [expected: sorted roles (empty for none), conflict: whether the nearest contracts disagree, nearest: their names] */
    private static Map oracle(Map c) {
        Map cs = c.cs
        Map t = c.t
        Map out = [:]
        HEAD.keySet().each { sig ->
            def guarded = (t.reach as Set<String>).findAll { cs[it].decls[sig] != null && cs[it].decls[sig].guard != null }
            if (guarded.isEmpty() && !(t.own as Map).containsKey(sig)) {
                return
            }
            def nearest = guarded.findAll { d -> !guarded.any { o -> o != d && ancestors(cs, o).contains(d) } }
            Map own = (t.own as Map)[sig] as Map
            Map r = [nearest: nearest, conflict: false, expected: []]
            if (own != null && own.guard != null) {
                r.expected = (own.guard as List<String>).sort(false)
            } else if (!nearest.isEmpty()) {
                def distinct = nearest.collect { (cs[it].decls[sig].guard as List<String>).toSet().sort(false) }.toSet()
                if (distinct.size() > 1) {
                    r.conflict = true
                } else {
                    r.expected = (cs[nearest[0]].decls[sig].guard as List<String>).sort(false)
                }
            }
            out[sig] = r
        }
        out
    }

    private static Map features(Map c) {
        Map cs = c.cs
        Map t = c.t
        Map oracle = c.oracle as Map
        Map f = [kind: t.kind]
        f.conflict = oracle.values().any { it.conflict }
        f.guarded = oracle.values().any { !it.conflict && it.expected }
        f.sameGuardTwoPaths = oracle.values().any { !it.conflict && (it.nearest as List).size() >= 2 }
        f.sameSigTwoContracts = HEAD.keySet().any { sig -> (t.reach as Set<String>).count { cs[it].decls[sig] != null } >= 2 }
        f.ownGuard = (t.own as Map).values().any { it.guard != null }
        // the case that #1327 broke: the guard of an @Introduction interface settles contracts whose nearest guards differ
        f.ownGuardOverConflict = t.kind == 'intro' && (t.own as Map).any { sig, o ->
            o.guard != null && oracle[sig] != null && (oracle[sig].nearest as List).collect {
                (cs[it].decls[sig].guard as List<String>).toSet()
            }.toSet().size() > 1
        }
        f.chainOverride = oracle.any { sig, r ->
            (r.nearest as List).size() >= 1 && (t.reach as Set<String>).count { cs[it].decls[sig]?.guard != null } > (r.nearest as List).size()
        }
        f.defaultMethod = (t.reach as Set<String>).any { n -> cs[n].decls.values().any { it.kind == 'default' } }
        f.privateGuarded = t.probeP
        f.staticGuarded = t.probeS
        f
    }

    // ------------------------------------------------------------------ rendering

    private static String ann(List<String> guard) {
        guard == null ? '' : "${SEC}({${guard.collect { '"' + it + '"' }.join(', ')}}) ".toString()
    }

    /** every hierarchy in its own package, with the order of the supertypes and of the members shuffled by the seed of the case */
    private static Map<String, String> render(Map c) {
        Map cs = c.cs
        Map t = c.t
        Random r = new Random(c.seed as long)
        String pkg = "res.c${c.id}".toString()
        Closure<List> order = { List l -> l.toList().tap { Collections.shuffle(it, r) } }
        Map<String, String> out = [:]
        cs.each { name, ct ->
            List<String> members = []
            (ct.decls as Map).each { sig, d ->
                members << (d.kind == 'default' ? "${ann(d.guard)}default ${HEAD[sig]} { return \"\"; }" : "${ann(d.guard)}${HEAD[sig]};")
            }
            if (ct.priv) {
                members << "${SEC}(\"${ct.priv}\") private String p() { return \"\"; }".toString()
            }
            if (ct.stat) {
                members << "${SEC}(\"${ct.stat}\") static String s() { return \"\"; }".toString()
            }
            String ext = ct.parents ? ' extends ' + order(ct.parents as List).join(', ') : ''
            out["${pkg}.${name}".toString()] = "package ${pkg}; public interface ${name}${ext} {\n  ${order(members).join('\n  ')}\n}\n".toString()
        }
        List<String> members = []
        if (t.kind == 'intro') {
            (t.own as Map).each { sig, o -> members << "${ann(o.guard)}${HEAD[sig]};".toString() }
            if (t.probeP) {
                members << 'String p();'
            }
            if (t.probeS) {
                members << 'String s();'
            }
            String ext = t.direct ? ' extends ' + order(t.direct as List).join(', ') : ''
            out["${pkg}.Target".toString()] = "package ${pkg}; ${ROOT} @res.Answering public interface Target${ext} {\n  ${order(members).join('\n  ')}\n}\n".toString()
        } else {
            String ext = ''
            if (t.hasBase) {
                List<String> baseMembers = []
                Set<String> baseReach = closure(cs, t.baseIfaces as List<String>)
                HEAD.keySet().each { sig ->
                    if (baseReach.any { cs[it].decls[sig] != null }) {
                        baseMembers << "public ${HEAD[sig]} { return \"\"; }".toString()
                    }
                }
                out["${pkg}.Base".toString()] = "package ${pkg}; public abstract class Base implements ${order(t.baseIfaces as List).join(', ')} {\n  ${order(baseMembers).join('\n  ')}\n}\n".toString()
                ext = ' extends Base'
            }
            (t.own as Map).each { sig, o -> members << "${ann(o.guard)}public ${HEAD[sig]} { return \"\"; }".toString() }
            if (t.probeP) {
                members << 'public String p() { return ""; }'
            }
            if (t.probeS) {
                members << 'public String s() { return ""; }'
            }
            String impl = t.direct ? ' implements ' + order(t.direct as List).join(', ') : ''
            out["${pkg}.Target".toString()] = "package ${pkg}; ${ROOT} public class Target${ext}${impl} {\n  ${order(members).join('\n  ')}\n}\n".toString()
        }
        out
    }

    // ------------------------------------------------------------------ compilation

    private static VisitorCompilation compilationOf(List<Map> cases) {
        def compilation = new VisitorCompilation().option(ProcessorOptions.CHECKS, 'false')
                .source('io.micronaut.security.annotation.Secured', SECURED)
                .source('res.Answering', ANSWERING)
        cases.each { c -> render(c).each { name, source -> compilation.source(name, source) } }
        compilation
    }

    /** the errors of the compilation, by the id of the hierarchy that they are about */
    private static Map<Integer, List<String>> errorsById(VisitorCompilation.Result result) {
        Map<Integer, List<String>> out = [:].withDefault { [] }
        result.diagnostics.findAll { it.kind == Diagnostic.Kind.ERROR }.each { d ->
            String message = d.getMessage(Locale.ROOT)
            def inMessage = (message =~ /res\.c(\d+)\./)
            def inSource = d.source == null ? null : (d.source.name =~ /\/res\/c(\d+)\//)
            Integer id = inMessage.find() ? inMessage.group(1) as int : (inSource != null && inSource.find() ? inSource.group(1) as int : null)
            out[id] << message.readLines().first()
        }
        out
    }

    /** case id -> guards of the bean as {@code name(parameters) -> one list of roles per executable method} */
    private static Map<Integer, Map<String, List<List<String>>>> readGuards(VisitorCompilation.Result result, List<Map> cases) {
        def urls = [result.classOutput.toURI().toURL()]
        System.getProperty('java.class.path').split(File.pathSeparator).each { urls.add(new File(it).toURI().toURL()) }
        def loader = new URLClassLoader(urls as URL[], ClassLoader.platformClassLoader)
        def thread = Thread.currentThread()
        def previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = loader
            Map<String, Map> raw = (Map<String, Map>) loader.loadClass(ContractGuardsReader.name).getMethod('readAll', List)
                    .invoke(null, cases.collect { "res.c${it.id}.Target".toString() })
            cases.collectEntries { c -> [(c.id as int): raw["res.c${c.id}.Target".toString()]] }
        } finally {
            thread.contextClassLoader = previous
            loader.close()
        }
    }

    // ------------------------------------------------------------------ checking

    /** the hierarchies whose nearest contracts disagree on a method with no guard of its own: one failing compilation, a conflict each */
    private static List<String> checkConflicts(List<Map> cases) {
        List<String> violations = []
        if (cases.isEmpty()) {
            return violations
        }
        def result = compilationOf(cases).compile()
        Map<Integer, List<String>> errors = errorsById(result)
        cases.each { c ->
            Set<String> expected = (c.oracle as Map).findAll { sig, r -> r.conflict }.keySet()
            List<String> messages = errors[c.id as int]
            Set<String> reported = messages.findAll { it.contains('guarded with different @Secured values') }
                    .collect { (it =~ /#(\w+)/)[0][1] as String }.toSet()
            if (messages.size() != messages.findAll { it.contains('guarded with different @Secured values') }.size()) {
                violations << "I2/I4 case ${c.id}: an error other than the conflict: ${messages}\n${describe(c)}".toString()
            } else if (reported != expected) {
                violations << "I2 case ${c.id}: expected the conflict on ${expected}, got ${reported ?: (result.success ? 'a successful compilation' : 'none')}\n${describe(c)}".toString()
            }
        }
        errors[null].each { violations << "unattributed error: ${it}".toString() }
        violations
    }

    /** the hierarchies without a conflict: one compilation, one read of every bean */
    private static List<String> checkGuards(List<Map> cases) {
        List<String> violations = []
        def result = compilationOf(cases).compile()
        if (!result.success) {
            errorsById(result).each { id, messages ->
                violations << "case ${id}: the compilation failed where the oracle expects none (a spurious conflict breaks I1/I2/I4): ${messages}\n${id == null ? '' : describe(cases.find { it.id == id })}".toString()
            }
            return violations
        }
        Map<Integer, Map<String, List<List<String>>>> guards = readGuards(result, cases)
        cases.each { c ->
            Map<String, List<List<String>>> beanGuards = guards[c.id as int]
            Map oracle = c.oracle as Map
            HEAD.keySet().each { sig ->
                Map r = oracle[sig]
                List<List<String>> entries = beanGuards[KEY[sig]]
                if (r == null) {
                    return
                }
                if (entries == null) {
                    // known gap: a guarded default method that an @Introduction interface inherits without redeclaring it has no executable method
                    boolean knownGap = c.t.kind == 'intro' && !(c.t.own as Map).containsKey(sig) &&
                            (c.t.reach as Set<String>).any { c.cs[it].decls[sig]?.kind == 'default' }
                    if (r.expected && !knownGap) {
                        violations << "I1 case ${c.id} ${sig}: expected ${r.expected}, but the bean has no executable method\n${describe(c)}".toString()
                    }
                    return
                }
                entries.each { List<String> actual ->
                    List<String> expected = r.expected as List<String>
                    if (actual != expected) {
                        String invariant = actual.isEmpty() ? 'I1 (guard dropped)' : expected.isEmpty() ? 'I1 (guard from nowhere)' :
                                actual.toSet() == expected.toSet() ? 'I3 (role applied twice)' : (r.nearest as List).size() >= 2 ? 'I3' : 'I1 (wrong guard)'
                        violations << "${invariant} case ${c.id} ${sig}: expected ${expected}, got ${actual}\n${describe(c)}".toString()
                    }
                }
            }
            ['p', 's'].each { sig ->
                (beanGuards[KEY[sig]] ?: []).findAll { !it.isEmpty() }.each { actual ->
                    violations << "I4 case ${c.id} ${sig}: a private or static method has the guard ${actual}\n${describe(c)}".toString()
                }
            }
        }
        violations
    }

    private static String describe(Map c) {
        render(c).toSorted { a, b -> a.key <=> b.key }.collect { it.value }.join()
    }

    private List<Map> sample() {
        rnd = new Random(SEED)
        (0..<CASES).collect { genCase(it) }
    }

    def "random contract hierarchies keep the guard invariants"() {
        given:
        List<Map> cases = sample()

        when:
        List<String> violations = checkConflicts(cases.findAll { it.features.conflict }) + checkGuards(cases.findAll { !it.features.conflict })

        then:
        violations.join('\n') == ''
    }

    def "the seeded sample covers the situations that the invariants are about"() {
        given:
        List<Map> cases = sample()

        expect:
        cases.size() == CASES
        cases.count { it.features[feature] == true } >= 1

        where:
        feature << ['conflict', 'guarded', 'sameGuardTwoPaths', 'sameSigTwoContracts', 'ownGuard', 'ownGuardOverConflict', 'chainOverride',
                    'defaultMethod', 'privateGuarded', 'staticGuarded']
    }
}
