package org.farmsuite.fhir.interceptors;

import ca.uhn.fhir.rest.api.server.SystemRequestDetails;
import ca.uhn.fhir.rest.server.exceptions.ForbiddenOperationException;
import ca.uhn.fhir.rest.server.servlet.ServletRequestDetails;
import org.farmsuite.sso.session.UserSessionModel;
import org.farmsuite.sso.session.UserSessionRepository;
import org.hl7.fhir.r5.model.Group;
import org.hl7.fhir.r5.model.Patient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Crear, modificar o borrar una plantilla de rol exige permiso sobre Permission; un Group normal no. */
class RoleTemplateWriteInterceptorTest {

	private UserSessionRepository sessions;
	private RoleTemplateWriteInterceptor interceptor;
	private final ServletRequestDetails request = new ServletRequestDetails();

	@BeforeEach
	void setUp() {
		sessions = mock(UserSessionRepository.class);
		interceptor = new RoleTemplateWriteInterceptor(sessions);
	}

	private void permissions(String... permissions) {
		UserSessionModel session = mock(UserSessionModel.class);
		when(session.getPermission()).thenReturn(List.of(permissions));
		when(sessions.getUserSession()).thenReturn(Optional.of(session));
	}

	private static Group template() {
		return new Group().setType(Group.GroupType.PRACTITIONER).setMembership(Group.GroupMembershipBasis.DEFINITIONAL);
	}

	private static Group personGroup() {
		return new Group().setType(Group.GroupType.PERSON).setMembership(Group.GroupMembershipBasis.ENUMERATED);
	}

	private void assertForbidden(Runnable write) {
		assertThatThrownBy(write::run).isInstanceOf(ForbiddenOperationException.class).hasMessageContaining("Permission");
	}

	private void assertAllowed(Runnable write) {
		assertThatCode(write::run).doesNotThrowAnyException();
	}

	@Test
	void groupPermissionsAloneDoNotLetYouWriteATemplate() {
		permissions("Group.rscud", "Patient.rs");

		assertForbidden(() -> interceptor.onCreated(template(), request));
		assertForbidden(() -> interceptor.onUpdated(template(), template(), request));
		assertForbidden(() -> interceptor.onDeleted(template(), request));
	}

	@Test
	void groupPermissionsStillWriteOrdinaryGroups() {
		permissions("Group.rscud");

		assertAllowed(() -> interceptor.onCreated(personGroup(), request));
		assertAllowed(() -> interceptor.onUpdated(personGroup(), personGroup(), request));
		assertAllowed(() -> interceptor.onDeleted(personGroup(), request));
	}

	@Test
	void turningAGroupIntoATemplateOrBackNeedsPermissionUpdate() {
		permissions("Group.u");

		assertForbidden(() -> interceptor.onUpdated(personGroup(), template(), request));
		assertForbidden(() -> interceptor.onUpdated(template(), personGroup(), request));
	}

	@Test
	void permissionWriteRightsLetYouWriteTemplates() {
		permissions("Group.rscud", "Permission.cud");

		assertAllowed(() -> interceptor.onCreated(template(), request));
		assertAllowed(() -> interceptor.onUpdated(template(), template(), request));
		assertAllowed(() -> interceptor.onUpdated(personGroup(), template(), request));
		assertAllowed(() -> interceptor.onDeleted(template(), request));
	}

	@Test
	void theOwnerWildcardLetsYouWriteTemplates() {
		permissions("*.rscud");

		assertAllowed(() -> interceptor.onCreated(template(), request));
		assertAllowed(() -> interceptor.onUpdated(template(), template(), request));
		assertAllowed(() -> interceptor.onDeleted(template(), request));
	}

	@Test
	void eachWriteNeedsItsOwnAction() {
		permissions("Permission.u");

		assertForbidden(() -> interceptor.onCreated(template(), request));
		assertAllowed(() -> interceptor.onUpdated(template(), template(), request));
		assertForbidden(() -> interceptor.onDeleted(template(), request));
	}

	@Test
	void malformedPermissionsAreIgnored() {
		permissions("Permission", "Permission.x", "*.zz", "Permission.d");

		assertForbidden(() -> interceptor.onCreated(template(), request));
		assertAllowed(() -> interceptor.onDeleted(template(), request));
	}

	@Test
	void withoutASessionTemplatesCannotBeWritten() {
		when(sessions.getUserSession()).thenReturn(Optional.empty());

		assertForbidden(() -> interceptor.onCreated(template(), request));
	}

	@Test
	void theServiceAccountIsNotRestricted() {
		when(sessions.isAdmin()).thenReturn(true);

		assertAllowed(() -> interceptor.onCreated(template(), request));
		assertAllowed(() -> interceptor.onUpdated(personGroup(), template(), request));
		assertAllowed(() -> interceptor.onDeleted(template(), request));
	}

	@Test
	void internalOperationsAreNotRestricted() {
		permissions("Group.rscud");

		assertAllowed(() -> interceptor.onCreated(template(), new SystemRequestDetails()));
		assertAllowed(() -> interceptor.onUpdated(template(), template(), new SystemRequestDetails()));
		assertAllowed(() -> interceptor.onDeleted(template(), new SystemRequestDetails()));
		assertAllowed(() -> interceptor.onCreated(template(), null));
	}

	@Test
	void otherResourcesAreNotLookedAt() {
		permissions("Patient.rscud");

		assertAllowed(() -> interceptor.onCreated(new Patient(), request));
		assertAllowed(() -> interceptor.onUpdated(new Patient(), new Patient(), request));
		assertAllowed(() -> interceptor.onDeleted(new Patient(), request));
	}
}
