package org.farmsuite.fhir.consent;

import org.farmsuite.fhir.consent.ConsentMatcher.Access;
import org.farmsuite.fhir.consent.ConsentMatcher.Actor;

import java.time.Instant;

/**
 * Quién puede ver los datos de un paciente según el RGPD, como lógica pura (sin FHIR ni base de
 * datos) para poder probarla entera.
 *
 * <ol>
 *   <li>Un animal o una planta no tienen consentimiento ni límite por organización: los ve y los edita
 *       cualquier sesión del tenant con permiso sobre {@code Patient}, sea cual sea su
 *       {@code managingOrganization}. Regla provisional: está previsto restringirlo a la organización
 *       propietaria y sus suborganizaciones.</li>
 *   <li>Una persona la ve, <b>sin consentimiento</b>, la organización que la gestiona
 *       ({@code Patient.managingOrganization}) y las suborganizaciones de esta: acceden por la
 *       relación asistencial.</li>
 *   <li>Una sesión sin organización la ve sin consentimiento solo si es la del propietario (owner) del
 *       tenant. Un miembro sin organización no tiene relación asistencial con nadie: es uno más del
 *       punto siguiente.</li>
 *   <li>Cualquier otro actor (una farmacia externa, otra granja, un médico autónomo, un miembro sin
 *       organización) solo con un {@code Consent} activo concedido a su practitioner o a su organización,
 *       y para el modo que pida (leer, escribir; borrar nunca).</li>
 * </ol>
 *
 * Un caso se permite a propósito y queda registrado como hueco, porque no se puede saber si quien
 * accede es externo: una persona sin {@code managingOrganization} (datos anteriores a que fuese
 * obligatorio) vista desde una sesión con organización.
 */
public final class PersonAccessPolicy {

	public enum Decision {
		ALLOW_NOT_A_PERSON,
		ALLOW_CARE_RELATIONSHIP,
		ALLOW_TENANT_OWNER,
		ALLOW_WITHOUT_ORGANIZATION_CONTEXT,
		ALLOW_CONSENT,
		DENY
	}

	/** ¿{@code organizationId} es {@code ancestorId} o cuelga de ella ({@code Organization.partOf})? */
	@FunctionalInterface
	public interface Hierarchy {
		boolean isWithin(String organizationId, String ancestorId);
	}

	/** ¿Hay un Consent activo que permita a ese actor este acceso a ese tipo de recurso de ese paciente ahora? */
	@FunctionalInterface
	public interface ConsentLookup {
		boolean permits(String patientId, Actor actor, String resourceType, Access access, Instant now);
	}

	/** ¿Es quien accede el propietario (owner) del tenant? Solo se pregunta si su sesión no tiene organización. */
	@FunctionalInterface
	public interface TenantOwner {
		boolean isOwner();
	}

	private PersonAccessPolicy() {
	}

	public static Decision decide(
		PatientFacts patient,
		Actor actor,
		String resourceType,
		Access access,
		Hierarchy hierarchy,
		ConsentLookup consents,
		Instant now
	) {
		return decide(patient, actor, resourceType, access, hierarchy, consents, now, false, () -> false);
	}

	/**
	 * {@code requireOrganization}: una sesión sin organización se deniega siempre, también la del owner.
	 * {@code owner}: si la sesión no tiene organización, ¿es la del propietario del tenant?
	 */
	public static Decision decide(
		PatientFacts patient,
		Actor actor,
		String resourceType,
		Access access,
		Hierarchy hierarchy,
		ConsentLookup consents,
		Instant now,
		boolean requireOrganization,
		TenantOwner owner
	) {
		String actorOrganizationId = actor.organizationId();
		if (patient.unresolved()) return Decision.DENY;
		if (patient.kind() != SubjectKind.PERSON) return Decision.ALLOW_NOT_A_PERSON;
		if (isBlank(actorOrganizationId)) {
			if (requireOrganization) return Decision.DENY;
			if (owner.isOwner()) return Decision.ALLOW_TENANT_OWNER;
			return byConsent(patient, actor, resourceType, access, consents, now);
		}
		if (isBlank(patient.managingOrganizationId())) return Decision.ALLOW_WITHOUT_ORGANIZATION_CONTEXT;
		if (hierarchy.isWithin(actorOrganizationId, patient.managingOrganizationId())) {
			return Decision.ALLOW_CARE_RELATIONSHIP;
		}
		return byConsent(patient, actor, resourceType, access, consents, now);
	}

	/**
	 * Un externo al tenant (entra por Consent: un médico autónomo, una farmacia) no tiene relación
	 * asistencial con nadie de él, así que no valen los atajos de {@link #decide}: los ids de organización
	 * no significan lo mismo entre tenants, no es el owner del tenant aunque no tenga organización y un
	 * animal o un árbol tampoco se abre solo porque no sea una persona. Todo paciente, de la clase que
	 * sea, se decide únicamente por un Consent que cubra al actor, el tipo y el modo pedidos.
	 */
	public static Decision decideForExternal(
		PatientFacts patient,
		Actor actor,
		String resourceType,
		Access access,
		ConsentLookup consents,
		Instant now
	) {
		if (patient.unresolved()) return Decision.DENY;
		return byConsent(patient, actor, resourceType, access, consents, now);
	}

	private static Decision byConsent(PatientFacts patient, Actor actor, String resourceType, Access access, ConsentLookup consents, Instant now) {
		return consents.permits(patient.patientId(), actor, resourceType, access, now)
			? Decision.ALLOW_CONSENT
			: Decision.DENY;
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
