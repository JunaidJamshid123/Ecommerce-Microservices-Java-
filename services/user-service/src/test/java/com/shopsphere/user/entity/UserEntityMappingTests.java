package com.shopsphere.user.entity;

import com.shopsphere.user.enums.AddressType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks that the user, role and address entities map correctly to the database. */
@SpringBootTest
@Transactional
class UserEntityMappingTests {

    @Autowired
    private EntityManager entityManager;

    @Test
    void persistsUserWithRolesAndAddresses() {
        Role customer = entityManager
                .createQuery("select r from Role r where r.name = 'ROLE_CUSTOMER'", Role.class)
                .getSingleResult();

        User user = newUser("jane@example.com");
        user.addRole(customer);

        UserAddress address = new UserAddress();
        address.setAddressLine("1 Main Street");
        address.setCity("Springfield");
        address.setCountry("US");
        address.setAddressType(AddressType.HOME);
        address.setDefaultAddress(true);
        user.addAddress(address);

        entityManager.persist(user);
        entityManager.flush();
        entityManager.clear();

        User reloaded = entityManager.find(User.class, user.getId());
        assertNotNull(reloaded.getId());
        assertNotNull(reloaded.getCreatedAt());
        assertNotNull(reloaded.getUpdatedAt());
        assertTrue(reloaded.isEnabled());
        assertEquals(1, reloaded.getRoles().size());
        assertEquals("ROLE_CUSTOMER", reloaded.getRoles().iterator().next().getName());
        assertEquals(1, reloaded.getAddresses().size());

        UserAddress reloadedAddress = reloaded.getAddresses().get(0);
        assertEquals(AddressType.HOME, reloadedAddress.getAddressType());
        assertTrue(reloadedAddress.isDefaultAddress());
        assertEquals(reloaded, reloadedAddress.getUser());
    }

    @Test
    void rejectsDuplicateEmail() {
        entityManager.persist(newUser("dup@example.com"));
        entityManager.flush();

        entityManager.persist(newUser("dup@example.com"));
        assertThrows(PersistenceException.class, entityManager::flush);
    }

    private static User newUser(String email) {
        User user = new User();
        user.setFirstName("Jane");
        user.setLastName("Doe");
        user.setEmail(email);
        user.setPassword("{bcrypt}placeholder-hash");
        return user;
    }
}
