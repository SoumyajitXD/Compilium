import importlib.util
import pathlib
import unittest

p = pathlib.Path(__file__).with_name('oculus_contract_audit.py')
s = importlib.util.spec_from_file_location('audit', p)
a = importlib.util.module_from_spec(s)
s.loader.exec_module(a)


class ContractTests(unittest.TestCase):
    def test_member_descriptor_and_inheritance(self):
        cs = {
            'A': dict(super=None, interfaces=[], fields=[('field', 'I', a.ACC_PUBLIC)],
                      methods=[('<init>', '()V', a.ACC_PUBLIC), ('foo', '(I)V', a.ACC_PUBLIC)]),
            'B': dict(super='A', interfaces=[], fields=[], methods=[])
        }
        self.assertTrue(a.resolve(cs, 'B', 'foo', '(I)V', 'method'))
        self.assertTrue(a.resolve(cs, 'B', 'field', 'I', 'field'))
        self.assertFalse(a.resolve(cs, 'B', 'foo', '(J)V', 'method'))
        self.assertFalse(a.resolve(cs, 'B', '<init>', '()V', 'method'))
        self.assertFalse(a.resolve(cs, 'B', 'missing', 'I', 'field'))

    def test_cycles_and_missing_hierarchy(self):
        cs = {
            'A': dict(super='B', interfaces=[], fields=[], methods=[]),
            'B': dict(super='A', interfaces=['C'], fields=[], methods=[])
        }
        self.assertFalse(a.resolve(cs, 'A', 'x', '()V', 'method'))

    def test_bad_class_rejected(self):
        with self.assertRaises(ValueError):
            a.parse(b'nope')

    def test_access_modifier_and_static_checks(self):
        cs = {
            'me/jellysquid/mods/sodium/Foo': dict(
                super=None, interfaces=[],
                fields=[('privField', 'I', a.ACC_PRIVATE), ('pkgField', 'I', 0), ('statField', 'I', a.ACC_PUBLIC | a.ACC_STATIC)],
                methods=[('instMethod', '()V', a.ACC_PUBLIC)]
            )
        }
        priv = a.resolve_member(cs, 'me/jellysquid/mods/sodium/Foo', 'privField', 'I', 'field')
        self.assertFalse(a.check_access_compatible('net/irisshaders/iris/User', priv))
        self.assertTrue(a.check_access_compatible('me/jellysquid/mods/sodium/Foo', priv))

        pkg = a.resolve_member(cs, 'me/jellysquid/mods/sodium/Foo', 'pkgField', 'I', 'field')
        self.assertFalse(a.check_access_compatible('net/irisshaders/iris/User', pkg))
        self.assertTrue(a.check_access_compatible('me/jellysquid/mods/sodium/Bar', pkg))

        stat = a.resolve_member(cs, 'me/jellysquid/mods/sodium/Foo', 'statField', 'I', 'field')
        self.assertTrue(stat['static'])
        inst = a.resolve_member(cs, 'me/jellysquid/mods/sodium/Foo', 'instMethod', '()V', 'method')
        self.assertFalse(inst['static'])

    def test_broken_mixin_contracts_detected(self):
        source = {
            'net/irisshaders/iris/compat/sodium/mixin/BrokenMixin': {
                'class_annotations': [{
                    'type': 'Lorg/spongepowered/asm/mixin/Mixin;',
                    'values': {'value': ['Lme/jellysquid/mods/sodium/Target;']}
                }],
                'field_annotations': {
                    'missingShadow:I': [{'type': 'Lorg/spongepowered/asm/mixin/Shadow;', 'values': {}}]
                },
                'method_annotations': {
                    'getMissing:()I': [{'type': 'Lorg/spongepowered/asm/mixin/gen/Accessor;', 'values': {'value': 'nope'}}],
                    'callMissing:()V': [{'type': 'Lorg/spongepowered/asm/mixin/gen/Invoker;', 'values': {'value': 'missingCall'}}],
                }
            }
        }
        target = {
            'me/jellysquid/mods/sodium/Target': {
                'super': None, 'interfaces': [], 'fields': [], 'methods': []
            }
        }
        config = {'package': 'net.irisshaders.iris.compat.sodium.mixin', 'mixins': ['BrokenMixin']}
        _, broken = a.audit_mixins(source, target, config, {'mappings': {}})
        issues = {b['issue'] for b in broken}
        self.assertIn('unresolved_shadow_field', issues)
        self.assertIn('unresolved_accessor', issues)
        self.assertIn('unresolved_invoker', issues)

    def test_missing_mixin_target_detected(self):
        source = {
            'net/irisshaders/iris/compat/sodium/mixin/MissingTargetMixin': {
                'class_annotations': [{
                    'type': 'Lorg/spongepowered/asm/mixin/Mixin;',
                    'values': {'targets': ['me.jellysquid.mods.sodium.DoesNotExist']}
                }],
                'field_annotations': {},
                'method_annotations': {}
            }
        }
        config = {'package': 'net.irisshaders.iris.compat.sodium.mixin', 'mixins': ['MissingTargetMixin']}
        _, broken = a.audit_mixins(source, {}, config, {'mappings': {}})
        self.assertEqual(broken[0]['issue'], 'missing_mixin_target')


if __name__ == '__main__':
    unittest.main()
