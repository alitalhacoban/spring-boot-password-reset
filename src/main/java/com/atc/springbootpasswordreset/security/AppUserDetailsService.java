package com.atc.springbootpasswordreset.security;

import com.atc.springbootpasswordreset.repository.UserRepository;
import com.atc.springbootpasswordreset.util.EmailNormalizer;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Service
public class AppUserDetailsService implements UserDetailsService {

	private final UserRepository userRepository;

	public AppUserDetailsService(UserRepository userRepository) {
		this.userRepository = userRepository;
	}

	@Override
	@Transactional(readOnly = true)
	public UserDetails loadUserByUsername(String username) {
		return userRepository.findByEmail(EmailNormalizer.normalize(username))
				.filter(user -> user.getPassword() != null)
				.map(user -> new AppUserPrincipal(user.getId(), user.getEmail(), user.getPassword()))
				.orElseThrow(() -> new UsernameNotFoundException("User not found."));
	}
}
