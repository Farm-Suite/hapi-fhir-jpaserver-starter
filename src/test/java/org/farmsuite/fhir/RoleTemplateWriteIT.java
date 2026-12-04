package org.farmsuite.fhir;

import ca.uhn.fhir.rest.server.exceptions.ForbiddenOperationException;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.r5.model.Group;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Las plantillas de rol ({@code Group} con {@code membership = definitional}) exigen permiso sobre
 * {@code Permission} para crearlas, modificarlas o borrarlas; los {@code Group} normales siguen con el
 * permiso de {@code Group}. Leer y buscar plantillas no cambia.
 */
class RoleTemplateWriteIT extends AbstractFarmSuiteServerIT {

	private static final List<String> GROUPS_ONLY = List.of("Group.rscud");
	private static final List<String> TEMPLATE_EDITOR = List.of("Group.rscud", "Permission.cud");
	private static final List<String> OWNER = List.of("*.rscud");

	@Test
	void withGroupPermissionsOnly_templatesCannotBeCreatedChangedOrDeleted() {
		IIdType existing = createAsServiceAccount(template("Médicos"));
		asHuman("pr-7", GROUPS_ONLY);

		assertThatThrownBy(() -> tenantClient.create().resource(template("Nueva")).execute())
			.isInstanceOf(ForbiddenOperationException.class);
		Group stored = tenantClient.read().resource(Group.class).withId(existing.getIdPart()).execute();
		stored.setName("Médicos y más");
		assertThatThrownBy(() -> tenantClient.update().resource(stored).execute())
			.isInstanceOf(ForbiddenOperationException.class);
		assertThatThrownBy(() -> tenantClient.delete().resourceById(existing).execute())
			.isInstanceOf(ForbiddenOperationException.class);
	}

	@Test
	void withGroupPermissionsOnly_ordinaryGroupsStillWork() {
		asHuman("pr-7", GROUPS_ONLY);

		IIdType id = tenantClient.create().resource(personGroup("Seguimiento")).execute().getId().toUnqualifiedVersionless();
		Group stored = tenantClient.read().resource(Group.class).withId(id.getIdPart()).execute();
		stored.setName("Seguimiento semanal");

		assertThatCode(() -> tenantClient.update().resource(stored).execute()).doesNotThrowAnyException();
		assertThatCode(() -> tenantClient.delete().resourceById(id).execute()).doesNotThrowAnyException();
	}

	@Test
	void withGroupUpdateOnly_switchingMembershipEitherWayIsRejected() {
		IIdType ordinary = createAsServiceAccount(personGroup("Seguimiento"));
		IIdType template = createAsServiceAccount(template("Médicos"));
		asHuman("pr-7", List.of("Group.rsu"));

		Group toTemplate = tenantClient.read().resource(Group.class).withId(ordinary.getIdPart()).execute();
		toTemplate.setMembership(Group.GroupMembershipBasis.DEFINITIONAL);
		assertThatThrownBy(() -> tenantClient.update().resource(toTemplate).execute())
			.isInstanceOf(ForbiddenOperationException.class);

		Group toOrdinary = tenantClient.read().resource(Group.class).withId(template.getIdPart()).execute();
		toOrdinary.setMembership(Group.GroupMembershipBasis.ENUMERATED);
		assertThatThrownBy(() -> tenantClient.update().resource(toOrdinary).execute())
			.isInstanceOf(ForbiddenOperationException.class);
	}

	@Test
	void withPermissionWriteRights_templatesAreWrittenAsBefore() {
		asHuman("pr-7", TEMPLATE_EDITOR);
		assertTemplateLifecycleWorks();
	}

	@Test
	void theOwnerWildcard_writesTemplatesAsBefore() {
		asHuman("pr-7", OWNER);
		assertTemplateLifecycleWorks();
	}

	@Test
	void readingAndSearchingTemplates_isUnchanged() {
		IIdType existing = createAsServiceAccount(template("Médicos"));
		asHuman("pr-7", List.of("Group.rs"));

		assertThat(tenantClient.read().resource(Group.class).withId(existing.getIdPart()).execute().getName()).isEqualTo("Médicos");
		assertThat(tenantClient.search().forResource(Group.class)
			.where(Group.MEMBERSHIP.exactly().code("definitional"))
			.returnBundle(org.hl7.fhir.r5.model.Bundle.class).execute().getEntry()).isNotEmpty();
	}

	@Test
	void theServiceAccount_isNotRestricted() {
		asServiceAccount("pr-admin");
		assertTemplateLifecycleWorks();
	}

	private void assertTemplateLifecycleWorks() {
		IIdType id = tenantClient.create().resource(template("Enfermería")).execute().getId().toUnqualifiedVersionless();
		Group stored = tenantClient.read().resource(Group.class).withId(id.getIdPart()).execute();
		stored.setName("Enfermería de planta");

		assertThatCode(() -> tenantClient.update().resource(stored).execute()).doesNotThrowAnyException();
		assertThatCode(() -> tenantClient.delete().resourceById(id).execute()).doesNotThrowAnyException();
	}

	private IIdType createAsServiceAccount(Group group) {
		asServiceAccount("pr-admin");
		return tenantClient.create().resource(group).execute().getId().toUnqualifiedVersionless();
	}

	private static Group template(String name) {
		return new Group().setType(Group.GroupType.PRACTITIONER).setMembership(Group.GroupMembershipBasis.DEFINITIONAL).setName(name);
	}

	private static Group personGroup(String name) {
		return new Group().setType(Group.GroupType.PERSON).setMembership(Group.GroupMembershipBasis.ENUMERATED).setName(name);
	}
}
